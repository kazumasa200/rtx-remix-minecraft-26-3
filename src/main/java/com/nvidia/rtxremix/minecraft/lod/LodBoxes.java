/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod;

import com.nvidia.rtxremix.HardcodedVertex;
import com.nvidia.rtxremix.InstanceInfoBlendEXT;
import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.minecraft.asset.RemixInstance;
import com.nvidia.rtxremix.minecraft.asset.RemixInstanceStore;
import com.nvidia.rtxremix.minecraft.asset.RemixMaterial;
import com.nvidia.rtxremix.minecraft.asset.RemixMesh;
import com.nvidia.rtxremix.minecraft.asset.RemixMeshStore;
import com.nvidia.rtxremix.minecraft.asset.RemixMeshSurface;
import com.nvidia.rtxremix.minecraft.terrain.TerrainAssetRetirementQueue;
import com.nvidia.rtxremix.minecraft.util.DirectBufferPool;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Boxes the LOD mod draws beyond Minecraft's terrain for itself or for another mod, such as
 * Distant Horizons' beacon beams past the render distance (#36). While Remix draws the world the
 * LOD mod's rendering is cancelled, so it draws none of them, and every group it holds becomes one
 * retained Remix mesh: a box that glows in the palette's emissive material at the terrain's
 * emission, as LOD lava does, the rest opaque in their colour. A group's mesh is built again when
 * its boxes change and retired once the group closes. A group that only means to show what lies
 * past the render distance, as the beacons do, keeps that cut here: the LOD mod makes it while it
 * draws, which it no longer does.
 *
 * <p>The LOD mod keeps a renderer of these groups per level and draws only the one of the level
 * the player is in. A group counts from its addition to a renderer until it is removed, that
 * renderer is cleared or closed, or the group closes, and is drawn only while its renderer is the
 * one the LOD mod draws. Leaving a dimension in single-player stops that level's renderer without
 * closing it or any of its groups, so following the groups' own close alone kept the last
 * dimension's beacon beams in the scene.
 *
 * <p>{@link #opened} and {@link #closed} run on any thread; everything else on the render thread.
 */
public final class LodBoxes {

    private static final Logger LOGGER = LoggerFactory.getLogger(LodBoxes.class);

    /** A group of boxes the LOD mod draws, as its mixin exposes it. */
    public interface Source {
        long rtxremix$id();

        /** Whether Remix should draw the group. */
        boolean rtxremix$drawn();

        /** Whether the group shows only what lies past Minecraft's render distance. */
        boolean rtxremix$beyondTerrainOnly();

        /** Hands every box to the consumer, with its corners in world blocks. */
        void rtxremix$forEachBox(BoxConsumer consumer);
    }

    @FunctionalInterface
    public interface BoxConsumer {
        void box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ, int rgb, boolean glows);
    }

    private static final InstanceInfoBlendEXT BLEND = InstanceInfoBlendEXT.textureTimesVertexColor();
    private static final int STRIDE = HardcodedVertex.STRIDE;
    private static final int FACES = 6;
    private static final int WHITE = 0xFFFFFFFF;
    /**
     * Groups opened and closed on the LOD mod's threads, in the order they were, applied on the
     * render thread: a group removed and added again between two frames stays.
     */
    private static final ConcurrentLinkedQueue<Event> EVENTS = new ConcurrentLinkedQueue<>();
    /** Stands for "the LOD mod draws no renderer now", as while a level loads. */
    public static final Object NO_RENDERER = new Object();

    private static final class Event {
        final Source source;
        /** The renderer the group was added to; null for a closing. */
        final Object renderer;

        Event(Source source, Object renderer) {
            this.source = source;
            this.renderer = renderer;
        }
    }

    /** A group the LOD mod holds, and the renderer that holds it. */
    private static final class Live {
        final Source source;
        Object renderer;

        Live(Source source, Object renderer) {
            this.source = source;
            this.renderer = renderer;
        }
    }

    private final List<Live> live = new ArrayList<>();
    private final Map<Long, Group> groups = new HashMap<>();
    private final Signature signature = new Signature();
    private int drawnGroups;

    private static final class Group {
        long signature;
        int boxes;
        boolean current;
        RemixInstance instance;
    }

    /** Called as the LOD mod adds a group to a renderer. */
    public static void opened(Source group, Object renderer) {
        EVENTS.add(new Event(group, renderer));
    }

    /** Called as the LOD mod removes a group from a renderer, empties or closes one, or closes a group. */
    public static void closed(Source group) {
        EVENTS.add(new Event(group, null));
    }

    /** Applies the queued openings and closings to the live groups, by identity. */
    void applyEvents() {
        Event event;
        while ((event = EVENTS.poll()) != null) {
            // By identity: the LOD mod's groups are lists, and equal ones would stand for each other.
            int at = -1;
            for (int i = 0; i < live.size(); i++) {
                if (live.get(i).source == event.source) {
                    at = i;
                    break;
                }
            }
            if (event.renderer != null) {
                if (at < 0) live.add(new Live(event.source, event.renderer));
                else live.get(at).renderer = event.renderer;
            } else if (at >= 0) {
                live.remove(at);
            }
        }
    }

    /** How many groups the LOD mod holds, for tests. */
    int liveCount() {
        return live.size();
    }

    /** Whether a group the LOD mod holds is drawn while it draws {@code shownRenderer}, for tests. */
    boolean isShown(Source source, Object shownRenderer) {
        for (int i = 0; i < live.size(); i++) {
            Live entry = live.get(i);
            if (entry.source == source) return shows(entry, shownRenderer);
        }
        return false;
    }

    /** How many groups the last update drew, for the performance report. */
    int drawnGroups() {
        return drawnGroups;
    }

    private static boolean shows(Live entry, Object shownRenderer) {
        return shownRenderer == null || entry.renderer == shownRenderer;
    }

    /**
     * Installs every group of the renderer the LOD mod draws whose boxes changed since the last
     * call, and retires the meshes of the rest. {@code shownRenderer} is that renderer, or null when
     * it cannot be told, which draws every group; {@code terrainRadius} is how far Minecraft's own
     * terrain reaches.
     */
    void update(RemixAPI api, RemixMaterial glow, RemixMaterial plain, TerrainAssetRetirementQueue retirement,
                Object shownRenderer, double cameraX, double cameraZ, double terrainRadius) {
        applyEvents();
        drawnGroups = 0;
        Source source;
        for (Group group : groups.values()) group.current = false;
        if (glow != null && plain != null) {
            signature.cameraX = cameraX;
            signature.cameraZ = cameraZ;
            for (int i = 0; i < live.size(); i++) {
                Live entry = live.get(i);
                source = entry.source;
                if (!shows(entry, shownRenderer) || !source.rtxremix$drawn()) continue;
                drawnGroups++;
                Group group = groups.get(source.rtxremix$id());
                if (group == null) {
                    group = new Group();
                    groups.put(source.rtxremix$id(), group);
                }
                group.current = true;
                signature.reset(source.rtxremix$beyondTerrainOnly() ? terrainRadius : -1.0);
                source.rtxremix$forEachBox(signature);
                if (group.signature == signature.value && group.boxes == signature.count
                        && (group.instance != null || signature.count == 0)) {
                    continue;
                }
                group.signature = signature.value;
                group.boxes = signature.count;
                retirement.retire(group.instance);
                group.instance = signature.count > 0 ? build(source, signature, api, glow, plain) : null;
            }
        }
        for (Iterator<Group> it = groups.values().iterator(); it.hasNext(); ) {
            Group group = it.next();
            if (group.current) continue;
            retirement.retire(group.instance);
            it.remove();
        }
    }

    /** Retires every group's mesh; the next update builds them afresh. */
    void clear(TerrainAssetRetirementQueue retirement) {
        for (Group group : groups.values()) retirement.retire(group.instance);
        groups.clear();
    }

    private static RemixInstance build(Source source, Signature counts, RemixAPI api,
                                       RemixMaterial glow, RemixMaterial plain) {
        Bucket glowing = new Bucket(counts.glowing, true);
        Bucket solid = new Bucket(counts.count - counts.glowing, false);
        double originX = Math.floor(counts.firstX);
        double originZ = Math.floor(counts.firstZ);
        source.rtxremix$forEachBox((minX, minY, minZ, maxX, maxY, maxZ, rgb, glows) -> {
            if (counts.cut(minX, minZ, maxX, maxZ)) return;
            (glows ? glowing : solid).box((float) (minX - originX), (float) minY, (float) (minZ - originZ),
                    (float) (maxX - originX), (float) maxY, (float) (maxZ - originZ), rgb);
        });
        List<RemixMeshSurface> surfaces = new ArrayList<>(2);
        glowing.addSurface(surfaces, glow);
        solid.addSurface(surfaces, plain);
        if (surfaces.isEmpty()) return null;
        RemixMesh mesh = new RemixMesh(surfaces.toArray(new RemixMeshSurface[0]));
        RemixInstance instance = null;
        try {
            RemixMeshStore.get().create(mesh);
            instance = new RemixInstance(mesh)
                    .setWorldTranslation(originX, 0.0, originZ)
                    .setBlendExt(BLEND)
                    .setDoubleSided(true);
            RemixInstanceStore.get().create(instance);
            instance.drawFast(api);
            return instance;
        } catch (RuntimeException e) {
            LOGGER.error("Failed to install a group of LOD boxes", e);
            if (instance != null && !instance.isDeleted()) instance.destroy();
            if (!mesh.isDeleted()) mesh.destroy();
            mesh.disposeData();
            return null;
        }
    }

    /**
     * Counts a group's boxes and hashes them, so an unchanged group keeps its mesh; a group shown
     * only past the terrain loses the boxes that stand within its reach, as the LOD mod cuts them.
     */
    private static final class Signature implements BoxConsumer {
        long value;
        int count;
        int glowing;
        double firstX;
        double firstZ;
        double cameraX;
        double cameraZ;
        /** Horizontal distance within which boxes are cut, or below zero to keep them all. */
        double cutRadius;

        void reset(double cutRadius) {
            this.cutRadius = cutRadius;
            value = 1;
            count = 0;
            glowing = 0;
        }

        /** Whether a box stands within the terrain's reach of a group shown only past it. */
        boolean cut(double minX, double minZ, double maxX, double maxZ) {
            if (cutRadius < 0.0) return false;
            double dx = (minX + maxX) * 0.5 - cameraX;
            double dz = (minZ + maxZ) * 0.5 - cameraZ;
            return dx * dx + dz * dz <= cutRadius * cutRadius;
        }

        @Override
        public void box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ, int rgb, boolean glows) {
            if (cut(minX, minZ, maxX, maxZ)) return;
            if (count == 0) {
                firstX = minX;
                firstZ = minZ;
            }
            count++;
            if (glows) glowing++;
            long h = value;
            h = h * 31 + Double.hashCode(minX);
            h = h * 31 + Double.hashCode(minY);
            h = h * 31 + Double.hashCode(minZ);
            h = h * 31 + Double.hashCode(maxX);
            h = h * 31 + Double.hashCode(maxY);
            h = h * 31 + Double.hashCode(maxZ);
            h = h * 31 + rgb;
            value = h * 31 + (glows ? 1 : 0);
        }
    }

    /** The quads of one material's boxes, six faces each. */
    private static final class Bucket {
        private final boolean palette;
        /** The boxes counted for it; the LOD mod's threads can add more before the build reads them. */
        private final int capacity;
        private ByteBuffer vertices;
        private ByteBuffer indices;
        private int quads;

        Bucket(int boxes, boolean palette) {
            this.palette = palette;
            this.capacity = boxes;
            if (boxes == 0) return;
            vertices = DirectBufferPool.acquire(boxes * FACES * 4 * STRIDE).order(ByteOrder.LITTLE_ENDIAN);
            indices = DirectBufferPool.acquire(boxes * FACES * 6 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        }

        void box(float x0, float y0, float z0, float x1, float y1, float z1, int rgb) {
            // A box added since the count waits for the next update, whose signature sees it.
            if (quads >= capacity * FACES) return;
            int color = 0xFF000000 | rgb;
            quad(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1, 0, 0, color);
            quad(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1, 0, 0, color);
            quad(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0, -1, 0, color);
            quad(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0, 1, 0, color);
            quad(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0, 0, -1, color);
            quad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0, 0, 1, color);
        }

        private void quad(float ax, float ay, float az, float bx, float by, float bz,
                          float cx, float cy, float cz, float dx, float dy, float dz,
                          float nx, float ny, float nz, int color) {
            int vertex = quads * 4;
            vertex(vertex, ax, ay, az, nx, ny, nz, color);
            vertex(vertex + 1, bx, by, bz, nx, ny, nz, color);
            vertex(vertex + 2, cx, cy, cz, nx, ny, nz, color);
            vertex(vertex + 3, dx, dy, dz, nx, ny, nz, color);
            int at = quads * 6 * Integer.BYTES;
            indices.putInt(at, vertex);
            indices.putInt(at + 4, vertex + 1);
            indices.putInt(at + 8, vertex + 2);
            indices.putInt(at + 12, vertex);
            indices.putInt(at + 16, vertex + 2);
            indices.putInt(at + 20, vertex + 3);
            quads++;
        }

        private void vertex(int index, float x, float y, float z, float nx, float ny, float nz, int color) {
            int at = index * STRIDE;
            vertices.putFloat(at, x);
            vertices.putFloat(at + 4, y);
            vertices.putFloat(at + 8, z);
            vertices.putFloat(at + 12, nx);
            vertices.putFloat(at + 16, ny);
            vertices.putFloat(at + 20, nz);
            // The glow reads its colour from the palette; the plain material's texture is one white texel.
            vertices.putFloat(at + 24, palette ? LodPalette.u(color & 0xFFFFFF) : 0.5f);
            vertices.putFloat(at + 28, palette ? LodPalette.v(color & 0xFFFFFF) : 0.5f);
            vertices.putInt(at + 32, palette ? WHITE : color);
            for (int pad = 36; pad < STRIDE; pad += 4) vertices.putInt(at + pad, 0);
        }

        /** Hands the data to a new surface, which then owns it. */
        void addSurface(List<RemixMeshSurface> surfaces, RemixMaterial material) {
            if (quads == 0) {
                DirectBufferPool.release(vertices);
                DirectBufferPool.release(indices);
                return;
            }
            surfaces.add(new RemixMeshSurface(material)
                    .setVertexData(vertices, quads * 4)
                    .setIndexData(indices, quads * 6));
        }
    }
}
