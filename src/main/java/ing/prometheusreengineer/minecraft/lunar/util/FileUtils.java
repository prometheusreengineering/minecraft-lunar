package ing.prometheusreengineer.minecraft.lunar.util;

import com.lunarclient.common.v1.Color;
import com.lunarclient.common.v1.Uuid;
import com.lunarclient.websocket.cosmetic.v2.Outfit;
import com.lunarclient.websocket.cosmetic.v2.OutfitTree;
import com.lunarclient.websocket.cosmetic.v2.UpdateLunarPlusColorRequest;
import com.lunarclient.websocket.emote.v1.EquippedEmote;
import com.lunarclient.websocket.spray.v1.EquippedSpray;
import ing.prometheusreengineer.minecraft.log.Log;
import ing.prometheusreengineer.minecraft.util.io.AtomicFiles;
import ing.prometheusreengineer.minecraft.util.os.OS;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class FileUtils {
    public static final Log log = Log.get("lunar", "saves");

    //lunar has no badge equipped when the id is -1
    private static final int NO_BADGE = -1;

    //old saves were relative to the working directory, which changes with how lunar is launched
    private static final Path legacyPath = Paths.get("prometheus", "saved").toAbsolutePath();

    static final Path basePath = OS.getConfigFolder().resolve("lunar");
    private static final Path badgePath = basePath.resolve("badge.bin");
    private static final Path legacyOutfitPath = basePath.resolve("outfit.bin");
    private static final Path outfitsPath = basePath.resolve("outfits.bin");
    private static final Path outfitTreePath = basePath.resolve("outfit_tree.bin");
    private static final Path emotesPath = basePath.resolve("emotes.bin");
    private static final Path spraysPath = basePath.resolve("sprays.bin");
    private static final Path logoColorPath = basePath.resolve("logo_color.bin");
    private static final Path lunarPlusPath = basePath.resolve("lunar_plus.bin");

    static {
        try {
            //create directories
            Files.createDirectories(basePath);
        } catch (IOException e) {
            log.warn("%s: could not create, nothing will be saved: %s", basePath, e.toString());
        }

        migrateLegacyFiles(legacyPath);
    }

    static void migrateLegacyFiles(Path legacyPath) {
        if (!Files.isDirectory(legacyPath) || legacyPath.equals(basePath)) {
            return;
        }

        //copy over anything we don't have yet, the legacy folder is left untouched
        for (String name : new String[]{"badge.bin", "outfit.bin", "emotes.bin", "sprays.bin"}) {
            Path source = legacyPath.resolve(name);
            Path target = basePath.resolve(name);

            if (Files.exists(source) && !Files.exists(target)) {
                try {
                    Files.copy(source, target);
                    log.info("%s: migrated to %s", source, target);
                } catch (IOException e) {
                    log.warn("%s: could not migrate: %s", source, e.toString());
                }
            }
        }
    }

    /**
     * Reports a failed read or write of one of our files. A file that isn't there yet is normal; disk and format
     * problems are one line; anything else (a changed Lunar) gets its stack trace.
     */
    private static void failed(Path file, String outcome, Throwable e) {
        if (e instanceof NoSuchFileException) log.debug("%s: not saved yet", file.getFileName());
        else if (e instanceof IOException) log.warn("%s: %s: %s", file.getFileName(), outcome, e.toString());
        else log.error("%s: %s", file.getFileName(), outcome, e);
    }

    public static void writeBadge(int badgeId) {
        try {
            AtomicFiles.write(badgePath, out -> new DataOutputStream(out).writeInt(badgeId));
        } catch (Throwable e) {
            failed(badgePath, "could not save, the change is lost", e);
        }
    }

    public static int readBadge() {
        int badgeId = NO_BADGE;

        try {
            byte[] bytes = Files.readAllBytes(badgePath);

            if (bytes.length == 1) {
                //legacy files hold a single unsigned byte, where -1 was stored as 0xFF
                int legacyId = bytes[0] & 0xFF;
                badgeId = legacyId == 0xFF ? NO_BADGE : legacyId;
            } else {
                badgeId = ByteBuffer.wrap(bytes).getInt();
            }
        } catch (Throwable e) {
            failed(badgePath, "unreadable, no badge equipped", e);
        }

        return badgeId;
    }

    public static Uuid randomUuid() {
        UUID uuid = UUID.randomUUID();
        return Uuid.newBuilder()
                .setHigh64(uuid.getMostSignificantBits())
                .setLow64(uuid.getLeastSignificantBits())
                .build();
    }

    public static void writeOutfits(List<Outfit> outfits) {
        try {
            AtomicFiles.write(outfitsPath, out -> {
                for (Outfit outfit : outfits) {
                    outfit.writeDelimitedTo(out);
                }
            });
        } catch (Throwable e) {
            failed(outfitsPath, "could not save, the change is lost", e);
        }
    }

    public static List<Outfit> readOutfits() {
        List<Outfit> outfits = new ArrayList<>();

        if (Files.exists(outfitsPath)) {
            try (InputStream is = Files.newInputStream(outfitsPath)) {
                while (is.available() > 0) {
                    Outfit outfit = Outfit.parseDelimitedFrom(is);
                    if (outfit != null) {
                        outfits.add(outfit);
                    }
                }
            } catch (Throwable e) {
                failed(outfitsPath, "unreadable, starting with no outfits", e);
            }
        } else if (Files.exists(legacyOutfitPath)) {
            //legacy saves only hold a single outfit
            try (InputStream is = Files.newInputStream(legacyOutfitPath)) {
                outfits.add(Outfit.newBuilder()
                        .setName("Prometheus")
                        .setFavorite(true)
                        .mergeFrom(Outfit.parseFrom(is))
                        .build());
            } catch (Throwable e) {
                failed(legacyOutfitPath, "unreadable, skipped", e);
            }
        }

        //lunar keys outfits by id, so every outfit needs a stable one
        boolean changed = false;
        for (int i = 0; i < outfits.size(); i++) {
            if (!outfits.get(i).hasId()) {
                outfits.set(i, outfits.get(i).toBuilder().setId(randomUuid()).build());
                changed = true;
            }
        }

        //create default outfit
        if (outfits.isEmpty()) {
            outfits.add(Outfit.newBuilder()
                    .setId(randomUuid())
                    .setName("Prometheus")
                    .setFavorite(true)
                    .build());
            changed = true;
        }

        if (changed) {
            writeOutfits(outfits);
        }

        return outfits;
    }

    public static void writeOutfitTree(OutfitTree outfitTree) {
        try {
            AtomicFiles.write(outfitTreePath, outfitTree::writeTo);
        } catch (Throwable e) {
            failed(outfitTreePath, "could not save, the change is lost", e);
        }
    }

    public static OutfitTree readOutfitTree(List<Outfit> outfits) {
        OutfitTree outfitTree = OutfitTree.getDefaultInstance();

        if (Files.exists(outfitTreePath)) {
            try (InputStream is = Files.newInputStream(outfitTreePath)) {
                outfitTree = OutfitTree.parseFrom(is);
            } catch (Throwable e) {
                failed(outfitTreePath, "unreadable, starting with no outfit selected", e);
            }
        }

        return fixOutfitTree(outfitTree, outfits);
    }

    //drop references to outfits that no longer exist, and fall back to the first outfit as default
    public static OutfitTree fixOutfitTree(OutfitTree outfitTree, List<Outfit> outfits) {
        Set<Uuid> ids = new HashSet<>();
        for (Outfit outfit : outfits) {
            ids.add(outfit.getId());
        }

        OutfitTree.Builder builder = OutfitTree.newBuilder();
        for (OutfitTree.ConditionalOutfit conditionalOutfit : outfitTree.getConditionalOutfitsList()) {
            if (ids.contains(conditionalOutfit.getOutfitId())) {
                builder.addConditionalOutfits(conditionalOutfit);
            }
        }

        if (outfitTree.hasDefaultOutfitId() && ids.contains(outfitTree.getDefaultOutfitId())) {
            builder.setDefaultOutfitId(outfitTree.getDefaultOutfitId());
        } else if (!outfits.isEmpty()) {
            builder.setDefaultOutfitId(outfits.get(0).getId());
        }

        return builder.build();
    }

    public static void writeEquippedEmotes(List<EquippedEmote> equippedEmotes) {
        try {
            AtomicFiles.write(emotesPath, out -> {
                for (EquippedEmote emote : equippedEmotes) {
                    emote.writeDelimitedTo(out);
                }
            });
        } catch (Throwable e) {
            failed(emotesPath, "could not save, the change is lost", e);
        }
    }

    public static List<EquippedEmote> readEquippedEmotes() {
        List<EquippedEmote> equippedEmotes = new ArrayList<>();

        try (InputStream is = Files.newInputStream(emotesPath)) {
            while (is.available() > 0) {
                EquippedEmote emote = EquippedEmote.parseDelimitedFrom(is);
                if (emote != null) {
                    equippedEmotes.add(emote);
                }
            }
        } catch (Throwable e) {
            failed(emotesPath, "unreadable, starting with no emotes equipped", e);
        }

        return equippedEmotes;
    }

    public static void writeEquippedSprays(List<EquippedSpray> equippedSprays) {
        try {
            AtomicFiles.write(spraysPath, out -> {
                for (EquippedSpray spray : equippedSprays) {
                    spray.writeDelimitedTo(out);
                }
            });
        } catch (Throwable e) {
            failed(spraysPath, "could not save, the change is lost", e);
        }
    }

    public static List<EquippedSpray> readEquippedSprays() {
        List<EquippedSpray> equippedSprays = new ArrayList<>();

        try (InputStream is = Files.newInputStream(spraysPath)) {
            while (is.available() > 0) {
                EquippedSpray spray = EquippedSpray.parseDelimitedFrom(is);
                if (spray != null) {
                    equippedSprays.add(spray);
                }
            }
        } catch (Throwable e) {
            failed(spraysPath, "unreadable, starting with no sprays equipped", e);
        }

        return equippedSprays;
    }

    public static void writeLogoColor(Color logoColor) {
        try {
            AtomicFiles.write(logoColorPath, logoColor::writeTo);
        } catch (Throwable e) {
            failed(logoColorPath, "could not save, the change is lost", e);
        }
    }

    public static Color readLogoColor() {
        Color logoColor = LunarPlus.color(LunarPlus.PINK_LOGO);

        try (InputStream is = Files.newInputStream(logoColorPath)) {
            Color saved = Color.parseFrom(is);
            //lunar only lets you pick a color it was offered, so one we no longer offer goes back to the default
            if (LunarPlus.isLogoColor(saved.getColor())) logoColor = saved;
            else log.info("%s: %s is no longer offered, using the default", logoColorPath.getFileName(), LunarPlus.hex(saved.getColor()));
        } catch (Throwable e) {
            failed(logoColorPath, "unreadable, using the default logo color", e);
        }

        return logoColor;
    }

    //the plus color and whether it's hidden, stored as lunar's own request to change them
    public static void writeLunarPlus(UpdateLunarPlusColorRequest lunarPlus) {
        try {
            AtomicFiles.write(lunarPlusPath, lunarPlus::writeTo);
        } catch (Throwable e) {
            failed(lunarPlusPath, "could not save, the change is lost", e);
        }
    }

    public static UpdateLunarPlusColorRequest readLunarPlus() {
        UpdateLunarPlusColorRequest lunarPlus = UpdateLunarPlusColorRequest.getDefaultInstance();

        try (InputStream is = Files.newInputStream(lunarPlusPath)) {
            lunarPlus = UpdateLunarPlusColorRequest.parseFrom(is);
        } catch (Throwable e) {
            failed(lunarPlusPath, "unreadable, using the default lunar+ color", e);
        }

        //lunar only lets you pick a color it was offered, and turns lunar+ off without one
        int rgb = lunarPlus.getPlusColor().getColor();
        if (!LunarPlus.isPlusColor(rgb)) {
            if (lunarPlus.hasPlusColor()) log.info("%s: %s is no longer offered, using the default", lunarPlusPath.getFileName(), LunarPlus.hex(rgb));
            lunarPlus = lunarPlus.toBuilder().setPlusColor(LunarPlus.color(LunarPlus.DEFAULT_PLUS)).build();
        }

        return lunarPlus;
    }
}
