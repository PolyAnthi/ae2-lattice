package dev.ae2lattice.client;

import java.io.IOException;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions;

/** Small, client-thread previews of already loaded sprites. No file lookup or GPU readback. */
final class WebIcons {
    private static final int MAX_ICONS = 512;
    private final Map<AEKey, String> cache = new HashMap<>();
    private final Set<AEKey> visible = new HashSet<>();
    private final Map<String, Integer> indices = new HashMap<>();
    private JsonArray sprites = new JsonArray();
    private int budget;

    void begin() {
        // Bound the amount of new image work in any one game tick, even on very large jobs.
        budget = 16;
        visible.clear();
        indices.clear();
        sprites = new JsonArray();
    }

    void clear() {
        cache.clear();
        begin();
    }

    void attach(JsonObject target, AEKey key) {
        if (!(key instanceof AEItemKey || key instanceof AEFluidKey)) return;
        String png = cache.get(key);
        if (png == null) {
            if (budget == 0 || cache.size() >= MAX_ICONS) return;
            budget--;
            try {
                png = read(key);
            } catch (IOException | RuntimeException | LinkageError unsupported) {
                // Custom renderers and atlas replacements need not provide a readable sprite.
                png = "";
            }
            cache.put(key, png);
        }
        visible.add(key);
        if (png.isEmpty()) return;
        int index = indices.computeIfAbsent(png, image -> {
            sprites.add(image);
            return sprites.size() - 1;
        });
        target.addProperty("icon", index);
    }

    void finish(JsonObject page) {
        // Switching CPU or starting a second job must free the previous job's icon budget.
        cache.keySet().retainAll(visible);
        if (!sprites.isEmpty()) page.add("sprites", sprites);
    }

    private static String read(AEKey key) throws IOException {
        var mc = Minecraft.getInstance();
        TextureAtlasSprite sprite;
        int tint;
        if (key instanceof AEItemKey item) {
            var stack = item.toStack();
            var model = mc.getItemRenderer().getModel(stack, mc.level, mc.player, 0);
            sprite = model.getParticleIcon();
            tint = mc.getItemColors().getColor(stack, 0);
        } else {
            var fluid = (AEFluidKey) key;
            var stack = fluid.toStack(1000);
            var extension = IClientFluidTypeExtensions.of(fluid.getFluid());
            var location = extension.getStillTexture(stack);
            if (location == null) return "";
            sprite = mc.getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(location);
            tint = extension.getTintColor(stack);
        }
        if (sprite == null || MissingTextureAtlasSprite.getLocation().equals(sprite.contents().name())) return "";
        int w = sprite.contents().width(), h = sprite.contents().height();
        try (var image = new NativeImage(16, 16, false)) {
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int pixel = sprite.getPixelRGBA(0, x * w / 16, y * h / 16);
                    image.setPixelRGBA(x, y, tinted(pixel, tint));
                }
            }
            return Base64.getEncoder().encodeToString(image.asByteArray());
        }
    }

    // NativeImage stores ABGR, while Forge colour handlers return RGB.
    static int tinted(int pixel, int tint) {
        int r = (pixel & 255) * (tint >> 16 & 255) / 255;
        int g = (pixel >> 8 & 255) * (tint >> 8 & 255) / 255;
        int b = (pixel >> 16 & 255) * (tint & 255) / 255;
        return (pixel & 0xff000000) | b << 16 | g << 8 | r;
    }
}
