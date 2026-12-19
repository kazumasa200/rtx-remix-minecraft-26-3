/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod;

import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * How strongly each colour of the blocks that give off light glows, by the texture pack's
 * emissive maps or this mod's built-in masks, so a lamp in the LOD terrain glows where the
 * placed block does: a lantern's flame, not its frame (#46). The LOD mod's tiles do not say
 * which sprite they came from, but it copies a sprite's opaque texels unchanged, so a glow copy's
 * colours, the quad's colour times the tile, tell the sprite that holds most of them, and each
 * texel's colour finds its glow in that sprite. Looked up across every sprite at once, a 128x
 * pack's 184,000 colours lay so close that a texel one off its own colour met another sprite's
 * exactly, and its glow, often none, left dark dots over a lamp.
 */
final class LodGlowTable {

    /**
     * How far apart, per channel, a copy's colour and its sprite's may lie: the tile's ratios and
     * the quad's colour are rounded, by one at most where the LOD mod did not cap the ratio.
     */
    static final int TOLERANCE = 2;
    private static final Logger LOGGER = LoggerFactory.getLogger(LodGlowTable.class);

    private final List<Sprite> sprites = new ArrayList<>();
    /** The sprites each colour appears in. */
    private final Int2ObjectOpenHashMap<int[]> spritesByRgb = new Int2ObjectOpenHashMap<>();

    /**
     * Below this a sprite's brightest glow is taken for no map at all, which leaves the copy
     * glowing whole: scaled to glow whole, a stray faint texel would light its colour everywhere.
     */
    static final int FAINTEST = 16;

    /**
     * One sprite's colours and how strongly each glows, its brightest at 1; a colour it holds twice
     * keeps its strongest glow.
     */
    static final class Sprite {
        private final Int2IntOpenHashMap glowByRgb = new Int2IntOpenHashMap();

        Sprite() {
            glowByRgb.defaultReturnValue(-1);
        }

        /**
         * How strongly {@code rgb} glows here, 0 to 1: the strongest of its own entry and those one
         * off it, the copy's rounding, or else the strongest of those {@link #TOLERANCE} off; NaN
         * when none lies that near. Its own entry alone left a dark dot on an end rod, whose rod
         * and base hold colours one apart.
         */
        float glow(int rgb) {
            int r = rgb >> 16 & 0xFF, g = rgb >> 8 & 0xFF, b = rgb & 0xFF;
            int glow = strongest(r, g, b, 1, -1);
            if (glow < 0) glow = strongest(r, g, b, TOLERANCE, 1);
            return glow < 0 ? Float.NaN : glow / 255f;
        }

        /** The strongest glow of the colours at most {@code reach} off on every channel and more than {@code inside}; -1 for none. */
        private int strongest(int r, int g, int b, int reach, int inside) {
            int glow = -1;
            for (int dr = -reach; dr <= reach; dr++) {
                for (int dg = -reach; dg <= reach; dg++) {
                    for (int db = -reach; db <= reach; db++) {
                        if (Math.max(Math.abs(dr), Math.max(Math.abs(dg), Math.abs(db))) <= inside) continue;
                        int other = neighbour(r + dr, g + dg, b + db);
                        if (other >= 0) glow = Math.max(glow, glowByRgb.get(other));
                    }
                }
            }
            return glow;
        }

        int size() {
            return glowByRgb.size();
        }
    }

    /** Adds a glowing sprite; false, adding nothing, when it glows nowhere above {@link #FAINTEST}. */
    boolean add(BlockTextureManager.GlowTexels texels) {
        return add(texels.argb(), texels.glow(), false);
    }

    boolean add(int[] argb, byte[] glow) {
        return add(argb, glow, false);
    }

    /** Adds a sprite that glows nowhere, a lamp's face that its pack leaves dark. */
    void addDark(int[] argb) {
        add(argb, new byte[argb.length], true);
    }

    /** Adds one sprite's texels; a clear texel is no colour. */
    private boolean add(int[] argb, byte[] glow, boolean dark) {
        Sprite sprite = new Sprite();
        int brightest = 0;
        for (int i = 0; i < argb.length; i++) {
            if (argb[i] >>> 24 == 0) continue;
            int rgb = argb[i] & 0xFFFFFF;
            int g = glow[i] & 0xFF;
            sprite.glowByRgb.put(rgb, Math.max(g, sprite.glowByRgb.get(rgb)));
            brightest = Math.max(brightest, g);
        }
        if (sprite.glowByRgb.isEmpty() || !dark && brightest < FAINTEST) return false;
        // Where it glows is the pack's; how strongly, the LOD Light Glow share of the whole copy, as
        // before: a froglight's map glows at a quarter everywhere, and the share dimmed it again.
        if (brightest > 0 && brightest < 255) {
            for (Int2IntMap.Entry entry : sprite.glowByRgb.int2IntEntrySet()) {
                entry.setValue(Math.round(entry.getIntValue() * 255f / brightest));
            }
        }
        int index = sprites.size();
        sprites.add(sprite);
        for (IntIterator it = sprite.glowByRgb.keySet().iterator(); it.hasNext(); ) {
            int rgb = it.nextInt();
            int[] known = spritesByRgb.get(rgb);
            int[] holders = known == null ? new int[1] : Arrays.copyOf(known, known.length + 1);
            holders[holders.length - 1] = index;
            spritesByRgb.put(rgb, holders);
        }
        return true;
    }

    /**
     * The sprite that holds most of a copy's colours, each within one; null when none holds any.
     * Only the texels {@code counted} marks vote, each once for a sprite.
     */
    Sprite likeliest(int[] rgb, boolean[] counted) {
        int[] votes = new int[sprites.size()];
        int[] votedFor = new int[sprites.size()];
        for (int i = 0; i < rgb.length; i++) {
            if (!counted[i]) continue;
            int r = rgb[i] >> 16 & 0xFF, g = rgb[i] >> 8 & 0xFF, b = rgb[i] & 0xFF;
            for (int dr = -1; dr <= 1; dr++) {
                for (int dg = -1; dg <= 1; dg++) {
                    for (int db = -1; db <= 1; db++) {
                        int other = neighbour(r + dr, g + dg, b + db);
                        int[] holders = other < 0 ? null : spritesByRgb.get(other);
                        if (holders == null) continue;
                        for (int sprite : holders) {
                            if (votedFor[sprite] == i + 1) continue;
                            votedFor[sprite] = i + 1;
                            votes[sprite]++;
                        }
                    }
                }
            }
        }
        // On a tie, the sprite with fewer colours: of a sibling and a lamp, the one that holds the copy closer.
        int best = -1;
        for (int sprite = 0; sprite < votes.length; sprite++) {
            if (votes[sprite] == 0) continue;
            if (best < 0 || votes[sprite] > votes[best]
                    || votes[sprite] == votes[best] && sprites.get(sprite).size() < sprites.get(best).size()) {
                best = sprite;
            }
        }
        return best < 0 ? null : sprites.get(best);
    }

    /** How many colours the table holds, over every sprite. */
    int size() {
        return spritesByRgb.size();
    }

    /** The colour of these channels, or -1 when one leaves 0 to 255. */
    private static int neighbour(int r, int g, int b) {
        if ((r | g | b) < 0 || r > 255 || g > 255 || b > 255) return -1;
        return r << 16 | g << 8 | b;
    }

    /**
     * Render thread, once the atlas and the block models are built: the glowing sprites of every
     * block state that gives off light, liquids aside, as its model draws them, and that block's
     * other sprites glowing nowhere, as the placed block's do; a lamp none of whose sprites glow
     * is left out, and glows whole. Sprites go in by name, so a tie between them always falls
     * the same way.
     */
    static LodGlowTable forLitBlocks(BlockTextureManager textures, BlockStateModelSet models) {
        Map<Identifier, TextureAtlasSprite> byId = new TreeMap<>(Comparator.comparing(Identifier::toString));
        Set<List<Identifier>> lamps = new HashSet<>();
        List<BlockStateModelPart> parts = new ArrayList<>();
        Set<Identifier> lamp = new TreeSet<>(Comparator.comparing(Identifier::toString));
        RandomSource random = RandomSource.create();
        boolean warned = false;
        for (Block block : BuiltInRegistries.BLOCK) {
            if (block instanceof LiquidBlock) continue;
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                if (state.getLightEmission() == 0) continue;
                lamp.clear();
                // A model another mod makes may throw; its block keeps glowing whole.
                try {
                    BlockStateModel model = models.get(state);
                    take(model.particleMaterial().sprite(), byId, lamp);
                    parts.clear();
                    random.setSeed(42L);
                    model.collectParts(random, parts);
                    for (BlockStateModelPart part : parts) {
                        for (Direction side : Direction.values()) {
                            part.getQuads(side).forEach(quad -> take(quad.materialInfo().sprite(), byId, lamp));
                        }
                        part.getQuads(null).forEach(quad -> take(quad.materialInfo().sprite(), byId, lamp));
                    }
                } catch (RuntimeException e) {
                    if (!warned) LOGGER.warn("Skipping {} for the LOD glow table", state, e);
                    warned = true;
                    continue;
                }
                lamps.add(List.copyOf(lamp));
            }
        }
        LodGlowTable table = new LodGlowTable();
        Set<Identifier> glowing = new HashSet<>();
        for (Identifier sprite : byId.keySet()) {
            BlockTextureManager.GlowTexels texels = textures.glowTexels(sprite);
            if (texels != null && table.add(texels)) glowing.add(sprite);
        }
        Set<Identifier> dark = new TreeSet<>(Comparator.comparing(Identifier::toString));
        for (List<Identifier> sprites : lamps) {
            if (sprites.stream().noneMatch(glowing::contains)) continue;
            for (Identifier sprite : sprites) {
                if (!glowing.contains(sprite)) dark.add(sprite);
            }
        }
        for (Identifier sprite : dark) {
            BlockTextureManager.GlowTexels texels = BlockTextureManager.darkTexels(byId.get(sprite));
            if (texels != null) table.addDark(texels.argb());
        }
        return table;
    }

    private static void take(TextureAtlasSprite sprite, Map<Identifier, TextureAtlasSprite> byId, Set<Identifier> lamp) {
        Identifier id = id(sprite);
        byId.putIfAbsent(id, sprite);
        lamp.add(id);
    }

    private static Identifier id(TextureAtlasSprite sprite) {
        return sprite.contents().name();
    }
}
