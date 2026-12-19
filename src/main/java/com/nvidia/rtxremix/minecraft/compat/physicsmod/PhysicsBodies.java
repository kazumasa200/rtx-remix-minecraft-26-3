/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.compat.physicsmod;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.nvidia.rtxremix.minecraft.RemixRenderer;
import com.nvidia.rtxremix.minecraft.RtxRemixMod;
import com.nvidia.rtxremix.minecraft.asset.SceneSpace;
import com.nvidia.rtxremix.minecraft.entity.EntityRenderContext;
import com.nvidia.rtxremix.minecraft.entity.RemixCapturingConsumer;
import com.nvidia.rtxremix.minecraft.entity.RemixEntityPass;
import com.nvidia.rtxremix.minecraft.entity.RemixEntitySubmitter;
import com.nvidia.rtxremix.minecraft.entity.RemixVertexConsumerProvider;
import com.nvidia.rtxremix.minecraft.mixin.TextureManagerAccessor;
import com.nvidia.rtxremix.minecraft.terrain.capture.BlockQuadEmitter;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import com.nvidia.rtxremix.minecraft.util.FailureLogThrottle;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.diebuddies.physics.IRigidBody;
import net.diebuddies.physics.Model;
import net.diebuddies.physics.PhysicsMod;
import net.diebuddies.physics.PhysicsRenderable;
import net.diebuddies.physics.PhysicsWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hands Physics Mod's rigid bodies (block and mob pieces, ragdolls, its 3D particles)
 * to Remix as entities, so they cast shadows and show in reflections (#35).
 *
 * <p>Physics Mod draws them through its own pipeline into the main target, which the
 * overlay layer laid over the Remix image flat. It packs each model's mesh into its own
 * GPU buffer once and then frees the CPU copy, so the packed vertices are read here as
 * they upload. Every frame, once Physics Mod has posed its bodies, each body is captured
 * as an owner of its own: its models are written under the body's rotation and scale
 * at its world position, so the submitter keeps a mesh per model and only moves the
 * instance. A body that has not moved since it was last submitted keeps its parts as
 * they are: submitted every frame, the 1600 pieces of six TNT took ten milliseconds a
 * frame long after they lay still, and kept, a quarter of one. While Remix draws them,
 * Physics Mod's own draws of them are skipped.
 *
 * <p>Render thread only: Physics Mod uploads, poses and frees its bodies there.
 */
public final class PhysicsBodies {
    private static final Logger LOGGER = LoggerFactory.getLogger(PhysicsBodies.class);
    private static final String TYPE_KEY = "physicsmod:body";
    private static final int UNCLASSIFIED = Integer.MIN_VALUE;

    private static final Map<Model, PhysicsModelGeometry> GEOMETRY = new WeakHashMap<>();
    /** The texture each GPU view belongs to, or null when none is registered under an id. */
    private static final Map<GpuTextureView, @Nullable Identifier> TEXTURE_IDS = new WeakHashMap<>();
    private static final Map<PhysicsRenderable, Shown> SHOWN = new WeakHashMap<>();
    private static final RemixVertexConsumerProvider PROVIDER = new RemixVertexConsumerProvider();
    private static final FailureLogThrottle FAILURES = new FailureLogThrottle(LOGGER, "Physics Mod body");
    private static final Matrix4f POSE = new Matrix4f();
    // One buffer suffices: the submit consumes the bones before the next body overwrites them.
    private static float[] bones = new float[0];
    private static boolean drawnByRemix;

    private PhysicsBodies() { }

    /** Whether this frame's bodies went to Remix, so Physics Mod must not draw them too. */
    public static boolean drawnByRemix() {
        return drawnByRemix;
    }

    /** Keeps a model's packed mesh as Physics Mod uploads it, before it frees the CPU copy. */
    public static void keep(Model model, ByteBuffer vertices, ByteBuffer indices, int indexCount, int stride) {
        GEOMETRY.put(model, PhysicsModelGeometry.read(vertices, indices, indexCount, stride));
    }

    /** Forgets a model whose GPU copy Physics Mod released; it draws it no more either. */
    public static void drop(Model model) {
        GEOMETRY.remove(model);
    }

    /**
     * Captures every body Physics Mod has, inside the view or not, as Physics Mod has
     * just posed them for this frame. A body absent from a frame is retired by the
     * submitter's {@code endFrame}.
     */
    public static void capture(@Nullable ClientLevel level) {
        FAILURES.endFrame();
        RemixRenderer renderer = RtxRemixMod.renderer;
        RemixEntitySubmitter submitter = level == null || renderer == null
                || EntityRenderContext.get().isActive() ? null : renderer.openEntityFrame();
        drawnByRemix = submitter != null;
        if (submitter == null) {
            return;
        }
        PhysicsWorld physics = PhysicsMod.getInstance(level).getPhysicsWorld();
        Vector3d offset = physics.getOffset();
        for (IRigidBody body : physics.getBodies()) {
            PhysicsRenderable owner = body.getEntity();
            if (owner == null || owner.models == null) {
                continue;
            }
            try {
                captureBody(owner, level, offset, submitter);
            } catch (Exception e) {
                FAILURES.noteFailure("capturing", "body " + owner.type, owner.getRenderTransformation(), e);
            }
        }
    }

    private static void captureBody(PhysicsRenderable owner, ClientLevel level, Vector3d offset,
                                    RemixEntitySubmitter submitter) {
        Matrix4f transform = owner.getRenderTransformation();
        // Remix cannot fade an opaque surface, so a body that vanishes shrinks instead.
        float scale = owner.getDespawnScale(level);
        if (!(scale > 0.0f)) {
            return;
        }
        POSE.identity().set3x3(transform).scale(scale);
        float red = owner.getRed();
        float green = owner.getGreen();
        float blue = owner.getBlue();
        Shown shown = SHOWN.computeIfAbsent(owner, ignored -> new Shown());
        long epoch = SceneSpace.epoch();
        if (shown.matches(transform, offset, scale, red, green, blue, epoch) && submitter.keepOwner(owner)) {
            return;
        }

        if (shown.blockLayer == UNCLASSIFIED) shown.blockLayer = blockLayer(owner);
        EntityRenderContext ctx = EntityRenderContext.get();
        PROVIDER.beginEntity();
        ctx.begin(true);
        // A block's pieces take the material its placed block takes, as a held block does.
        ctx.setBlockItemLayer(shown.blockLayer);
        List<RemixVertexConsumerProvider.CapturedLayer> layers;
        try {
            List<Model> models = owner.models;
            for (int i = 0; i < models.size(); i++) {
                Model model = models.get(i);
                PhysicsModelGeometry geometry = GEOMETRY.get(model);
                Identifier texture = geometry == null ? null : textureId(model.textureID);
                if (texture == null) {
                    continue;
                }
                VertexConsumer out = PROVIDER.getBuffer(model.translucent
                        || shown.blockLayer == BlockTextureManager.L_TRANS
                                && BlockTextureManager.BLOCK_ATLAS_ID.equals(texture)
                        ? RenderTypes.entityTranslucent(texture)
                        : RenderTypes.entityCutout(texture));
                if (out instanceof RemixCapturingConsumer capturing) {
                    // A part of its own for each model: a mob's piece carries a model for its
                    // body texture and one per layer over it, such as a villager's type, in no
                    // matching order, and the submitter paints a layer into the body's texture
                    // only when each of its parts repeats one of the body's.
                    capturing.beginCuboid(POSE);
                }
                geometry.write(out, POSE, model.textureMatrix, red, green, blue, owner.info instanceof BlockState);
            }
            layers = PROVIDER.endEntity();
        } finally {
            // The bone count stays readable for the snapshot below.
            ctx.reset();
        }
        if (layers.isEmpty()) {
            return;
        }
        bones = ctx.snapshotBoneTransforms(bones);
        Vec3 position = new Vec3(transform.m30() + offset.x, transform.m31() + offset.y, transform.m32() + offset.z);
        submitter.submitEntity(new RemixEntityPass.EntityCaptureResult(
                owner, position, 0.0f, layers, bones, ctx.getBoneCount(), TYPE_KEY, false), Vec3.ZERO);
        shown.set(transform, offset, scale, red, green, blue, epoch);
    }

    /**
     * The terrain layer of the block a piece broke from, which terrain and a held block ask
     * the same way, or {@link EntityRenderContext#NO_BLOCK_ITEM} for any other body. Physics
     * Mod marks no block piece translucent and draws them all cut out, so a glass's partly
     * transparent texels came out opaque (#35). A cut-out or solid block whose sprite terrain
     * draws with subsurface scattering is marked so, as its particle sprite says: without it,
     * the grass Physics Mod swings around the player was lit as a bluish green band against
     * the grass beyond. A block that gives off light, or whose sprite glows, is not, since the
     * subsurface material has no emission, as terrain gives a glowing sprite emission first.
     */
    private static int blockLayer(PhysicsRenderable owner) {
        if (!(owner.info instanceof BlockState state)) return EntityRenderContext.NO_BLOCK_ITEM;
        int layer = BlockTextureManager.layerType(BlockQuadEmitter.classifyBlockLayer(state));
        if (layer == BlockTextureManager.L_TRANS || layer == BlockTextureManager.L_GLASS) return layer;
        BlockTextureManager textures = BlockTextureManager.get();
        BlockTextureManager.SpriteEntry sprite = textures == null ? null : textures.getSpriteById(
                Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state)
                        .particleMaterial().sprite().contents().name());
        return sprite != null && sprite.hasSSS && !sprite.hasEmission && state.getLightEmission() == 0
                ? layer | EntityRenderContext.BLOCK_SUBSURFACE : layer;
    }

    /** Physics Mod keeps a model's texture as a GPU view; the capture names textures by id. */
    private static @Nullable Identifier textureId(@Nullable GpuTextureView view) {
        if (view == null) {
            return null;
        }
        if (TEXTURE_IDS.containsKey(view)) {
            return TEXTURE_IDS.get(view);
        }
        Identifier found = null;
        for (Map.Entry<Identifier, AbstractTexture> entry : ((TextureManagerAccessor) Minecraft.getInstance()
                .getTextureManager()).rtxremix$byPath().entrySet()) {
            try {
                if (entry.getValue().getTextureView() == view) {
                    found = entry.getKey();
                    break;
                }
            } catch (IllegalStateException notLoaded) {
                // A texture that has no view yet is not the one asked for.
            }
        }
        TEXTURE_IDS.put(view, found);
        return found;
    }

    /**
     * What a body was last submitted as. Its parts sit in scene space, so a move of the
     * scene origin counts as a change. A body in a heap of rubble never quite settles: it
     * trembles by about a millimetre a frame, so a move of less than five millimetres from
     * the transform last submitted is none, and a body creeping further is drawn where it
     * has got to once it has.
     */
    private static final class Shown {
        private static final float STILL = 5.0e-3f;

        /** The body's block layer, worked out once ({@link PhysicsBodies#blockLayer}). */
        int blockLayer = UNCLASSIFIED;

        private final Matrix4f transform = new Matrix4f();
        private double x, y, z;
        private float scale, red, green, blue;
        private long epoch = Long.MIN_VALUE;

        boolean matches(Matrix4f transform, Vector3d offset, float scale, float red, float green, float blue,
                        long epoch) {
            return epoch == this.epoch && transform.equals(this.transform, STILL)
                    && offset.x == x && offset.y == y && offset.z == z
                    && scale == this.scale && red == this.red && green == this.green && blue == this.blue;
        }

        void set(Matrix4f transform, Vector3d offset, float scale, float red, float green, float blue, long epoch) {
            this.transform.set(transform);
            x = offset.x;
            y = offset.y;
            z = offset.z;
            this.scale = scale;
            this.red = red;
            this.green = green;
            this.blue = blue;
            this.epoch = epoch;
        }
    }
}
