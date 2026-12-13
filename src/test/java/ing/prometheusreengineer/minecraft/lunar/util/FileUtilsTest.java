package ing.prometheusreengineer.minecraft.lunar.util;

import com.lunarclient.common.v1.Color;
import com.lunarclient.common.v1.Uuid;
import com.lunarclient.websocket.cosmetic.v2.EquippedCosmetic;
import com.lunarclient.websocket.cosmetic.v2.Outfit;
import com.lunarclient.websocket.cosmetic.v2.OutfitTree;
import com.lunarclient.websocket.cosmetic.v2.UpdateLunarPlusColorRequest;
import com.lunarclient.websocket.emote.v1.EquippedEmote;
import com.lunarclient.websocket.spray.v1.EquippedSpray;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class FileUtilsTest {
    @BeforeEach
    void reset() throws IOException {
        Saves.reset();
    }

    private static Path file(String name) {
        return Saves.folder().resolve(name);
    }

    private static void write(String name, byte... bytes) throws IOException {
        Files.write(file(name), bytes);
    }

    /** A directory where the file should be: reading it fails with an IOException, writing it fails too. */
    private static void block(String name) throws IOException {
        Files.createDirectories(file(name).resolve("blocked"));
    }

    private static Outfit outfit(String name) {
        return Outfit.newBuilder().setId(FileUtils.randomUuid()).setName(name).build();
    }

    @Test
    void savesLiveUnderThePrometheusFolderFromTheEnvironment() {
        String folder = System.getenv("PROMETHEUS_FOLDER");
        assertNotNull(folder, "surefire sets PROMETHEUS_FOLDER");
        assertTrue(Saves.folder().startsWith(Paths.get(folder).toAbsolutePath()), Saves.folder().toString());
    }

    // badge.bin

    @Test
    void noBadgeIsEquippedUntilOneIsSaved() {
        assertEquals(-1, FileUtils.readBadge());
    }

    @Test
    void badgeRoundTrips() {
        FileUtils.writeBadge(12);
        assertEquals(12, FileUtils.readBadge());
        FileUtils.writeBadge(-1);
        assertEquals(-1, FileUtils.readBadge());
    }

    @Test
    void badgeIsWrittenAsFourBytes() throws IOException {
        FileUtils.writeBadge(300);
        assertArrayEquals(new byte[]{0, 0, 1, 44}, Files.readAllBytes(file("badge.bin")));
    }

    @Test
    void legacySingleByteBadgesAreRead() throws IOException {
        write("badge.bin", (byte) 5);
        assertEquals(5, FileUtils.readBadge());
        write("badge.bin", (byte) 200);
        assertEquals(200, FileUtils.readBadge());
        //0xFF was how -1 was stored
        write("badge.bin", (byte) 0xFF);
        assertEquals(-1, FileUtils.readBadge());
    }

    @Test
    void aTruncatedBadgeFileMeansNoBadge() throws IOException {
        write("badge.bin", (byte) 0, (byte) 1);
        assertEquals(-1, FileUtils.readBadge());
    }

    @Test
    void anUnreadableBadgeFileMeansNoBadge() throws IOException {
        block("badge.bin");
        assertEquals(-1, FileUtils.readBadge());
    }

    @Test
    void aBadgeThatCannotBeSavedIsDropped() throws IOException {
        block("badge.bin");
        FileUtils.writeBadge(3);
        assertTrue(Files.isDirectory(file("badge.bin")));
    }

    // outfits.bin

    @Test
    void aDefaultOutfitIsCreatedAndSavedWhenThereAreNone() {
        List<Outfit> outfits = FileUtils.readOutfits();
        assertEquals(1, outfits.size());
        Outfit outfit = outfits.get(0);
        assertEquals("Prometheus", outfit.getName());
        assertTrue(outfit.getFavorite());
        assertTrue(outfit.hasId());
        assertTrue(Files.exists(file("outfits.bin")));
        //and it's stable: the next read returns the same outfit
        assertEquals(outfits, FileUtils.readOutfits());
    }

    @Test
    void outfitsRoundTripInOrder() {
        List<Outfit> outfits = Arrays.asList(outfit("one"),
                outfit("two").toBuilder().addCosmetics(EquippedCosmetic.newBuilder().setCosmeticId(42).setClothCloak(true)).build(),
                outfit("three"));
        FileUtils.writeOutfits(outfits);
        assertEquals(outfits, FileUtils.readOutfits());
    }

    @Test
    void outfitsWithoutAnIdGetOneAndItIsSaved() {
        FileUtils.writeOutfits(Collections.singletonList(Outfit.newBuilder().setName("no id").build()));
        Outfit read = FileUtils.readOutfits().get(0);
        assertTrue(read.hasId());
        assertEquals("no id", read.getName());
        assertEquals(read, FileUtils.readOutfits().get(0));
    }

    @Test
    void aLegacySingleOutfitIsReadWhenThereIsNoOutfitsFile() throws IOException {
        Outfit legacy = Outfit.newBuilder().addCosmetics(EquippedCosmetic.newBuilder().setCosmeticId(7)).build();
        try (OutputStream out = Files.newOutputStream(file("outfit.bin"))) {
            legacy.writeTo(out);
        }
        List<Outfit> outfits = FileUtils.readOutfits();
        assertEquals(1, outfits.size());
        Outfit outfit = outfits.get(0);
        assertEquals("Prometheus", outfit.getName());
        assertTrue(outfit.getFavorite());
        assertTrue(outfit.hasId());
        assertEquals(7, outfit.getCosmetics(0).getCosmeticId());
        //converted: outfits.bin now holds it
        assertTrue(Files.exists(file("outfits.bin")));
    }

    @Test
    void anUnreadableLegacyOutfitIsSkipped() throws IOException {
        write("outfit.bin", (byte) 0xFF, (byte) 0xFF, (byte) 0xFF);
        List<Outfit> outfits = FileUtils.readOutfits();
        assertEquals(1, outfits.size());
        assertEquals("Prometheus", outfits.get(0).getName());
    }

    @Test
    void aCorruptOutfitsFileStartsOverWithTheDefaultOutfit() throws IOException {
        write("outfits.bin", (byte) 0x7F, (byte) 0xFF, (byte) 0xFF);
        List<Outfit> outfits = FileUtils.readOutfits();
        assertEquals(1, outfits.size());
        assertEquals("Prometheus", outfits.get(0).getName());
    }

    @Test
    void outfitsThatCannotBeSavedAreDropped() throws IOException {
        block("outfits.bin");
        FileUtils.writeOutfits(Collections.singletonList(outfit("lost")));
        assertTrue(Files.isDirectory(file("outfits.bin")));
    }

    @Test
    void randomUuidsDiffer() {
        Set<Uuid> ids = new HashSet<>();
        for (int i = 0; i < 100; i++) ids.add(FileUtils.randomUuid());
        assertEquals(100, ids.size());
    }

    // outfit_tree.bin

    @Test
    void theFirstOutfitIsTheDefaultWhenNothingIsSelected() {
        List<Outfit> outfits = Arrays.asList(outfit("a"), outfit("b"));
        OutfitTree tree = FileUtils.readOutfitTree(outfits);
        assertEquals(outfits.get(0).getId(), tree.getDefaultOutfitId());
        assertEquals(0, tree.getConditionalOutfitsCount());
    }

    @Test
    void outfitTreeRoundTrips() {
        List<Outfit> outfits = Arrays.asList(outfit("a"), outfit("b"));
        OutfitTree tree = OutfitTree.newBuilder()
                .setDefaultOutfitId(outfits.get(1).getId())
                .addConditionalOutfits(OutfitTree.ConditionalOutfit.newBuilder().setOutfitId(outfits.get(0).getId()))
                .build();
        FileUtils.writeOutfitTree(tree);
        assertEquals(tree, FileUtils.readOutfitTree(outfits));
    }

    @Test
    void referencesToDeletedOutfitsAreDropped() {
        Outfit kept = outfit("kept");
        Outfit deleted = outfit("deleted");
        OutfitTree tree = OutfitTree.newBuilder()
                .setDefaultOutfitId(deleted.getId())
                .addConditionalOutfits(OutfitTree.ConditionalOutfit.newBuilder().setOutfitId(deleted.getId()))
                .addConditionalOutfits(OutfitTree.ConditionalOutfit.newBuilder().setOutfitId(kept.getId()))
                .build();
        OutfitTree fixed = FileUtils.fixOutfitTree(tree, Collections.singletonList(kept));
        assertEquals(kept.getId(), fixed.getDefaultOutfitId());
        assertEquals(1, fixed.getConditionalOutfitsCount());
        assertEquals(kept.getId(), fixed.getConditionalOutfits(0).getOutfitId());
    }

    @Test
    void anOutfitTreeWithNoOutfitsHasNoDefault() {
        OutfitTree fixed = FileUtils.fixOutfitTree(OutfitTree.getDefaultInstance(), new ArrayList<Outfit>());
        assertFalse(fixed.hasDefaultOutfitId());
    }

    @Test
    void aCorruptOutfitTreeFallsBackToTheFirstOutfit() throws IOException {
        write("outfit_tree.bin", (byte) 0x7F, (byte) 0xFF);
        List<Outfit> outfits = Collections.singletonList(outfit("only"));
        assertEquals(outfits.get(0).getId(), FileUtils.readOutfitTree(outfits).getDefaultOutfitId());
    }

    @Test
    void anOutfitTreeThatCannotBeSavedIsDropped() throws IOException {
        block("outfit_tree.bin");
        FileUtils.writeOutfitTree(OutfitTree.getDefaultInstance());
        assertTrue(Files.isDirectory(file("outfit_tree.bin")));
    }

    // emotes.bin / sprays.bin

    @Test
    void emotesRoundTrip() {
        assertTrue(FileUtils.readEquippedEmotes().isEmpty());
        List<EquippedEmote> emotes = Arrays.asList(
                EquippedEmote.newBuilder().setEmoteId(3).setSlotNumber(1).build(),
                EquippedEmote.newBuilder().setEmoteId(9).setSlotNumber(2).setAttachedJamId(4).build());
        FileUtils.writeEquippedEmotes(emotes);
        assertEquals(emotes, FileUtils.readEquippedEmotes());
    }

    @Test
    void aCorruptEmotesFileMeansNoneEquipped() throws IOException {
        write("emotes.bin", (byte) 0x7F, (byte) 0xFF);
        assertTrue(FileUtils.readEquippedEmotes().isEmpty());
    }

    @Test
    void emotesThatCannotBeSavedAreDropped() throws IOException {
        block("emotes.bin");
        FileUtils.writeEquippedEmotes(Collections.singletonList(EquippedEmote.newBuilder().setEmoteId(1).build()));
        assertTrue(Files.isDirectory(file("emotes.bin")));
    }

    @Test
    void spraysRoundTrip() {
        assertTrue(FileUtils.readEquippedSprays().isEmpty());
        List<EquippedSpray> sprays = Arrays.asList(
                EquippedSpray.newBuilder().setSprayId(5).setSlotNumber(0).build(),
                EquippedSpray.newBuilder().setSprayId(6).setSlotNumber(1).build());
        FileUtils.writeEquippedSprays(sprays);
        assertEquals(sprays, FileUtils.readEquippedSprays());
    }

    @Test
    void aCorruptSpraysFileMeansNoneEquipped() throws IOException {
        write("sprays.bin", (byte) 0x7F, (byte) 0xFF);
        assertTrue(FileUtils.readEquippedSprays().isEmpty());
    }

    @Test
    void spraysThatCannotBeSavedAreDropped() throws IOException {
        block("sprays.bin");
        FileUtils.writeEquippedSprays(Collections.singletonList(EquippedSpray.newBuilder().setSprayId(1).build()));
        assertTrue(Files.isDirectory(file("sprays.bin")));
    }

    // logo_color.bin

    @Test
    void theLogoIsPinkUntilAnotherColorIsSaved() {
        assertEquals(LunarPlus.PINK_LOGO, FileUtils.readLogoColor().getColor());
    }

    @Test
    void logoColorRoundTrips() {
        FileUtils.writeLogoColor(LunarPlus.color(LunarPlus.WHITE_LOGO));
        assertEquals(LunarPlus.WHITE_LOGO, FileUtils.readLogoColor().getColor());
    }

    @Test
    void aLogoColorNoLongerOfferedFallsBackToPink() {
        FileUtils.writeLogoColor(Color.newBuilder().setColor(0x123456).build());
        assertEquals(LunarPlus.PINK_LOGO, FileUtils.readLogoColor().getColor());
    }

    @Test
    void aCorruptLogoColorFallsBackToPink() throws IOException {
        write("logo_color.bin", (byte) 0x7F, (byte) 0xFF);
        assertEquals(LunarPlus.PINK_LOGO, FileUtils.readLogoColor().getColor());
    }

    @Test
    void aLogoColorThatCannotBeSavedIsDropped() throws IOException {
        block("logo_color.bin");
        FileUtils.writeLogoColor(LunarPlus.color(LunarPlus.WHITE_LOGO));
        assertTrue(Files.isDirectory(file("logo_color.bin")));
    }

    // lunar_plus.bin

    @Test
    void lunarPlusStartsWithTheFirstColorShown() {
        UpdateLunarPlusColorRequest plus = FileUtils.readLunarPlus();
        assertEquals(LunarPlus.DEFAULT_PLUS, plus.getPlusColor().getColor());
        assertFalse(plus.getPlusHidden());
    }

    @Test
    void lunarPlusRoundTripsWithItsHiddenFlag() {
        FileUtils.writeLunarPlus(UpdateLunarPlusColorRequest.newBuilder()
                .setPlusColor(LunarPlus.color(0xFFAA00)).setPlusHidden(true).build());
        UpdateLunarPlusColorRequest plus = FileUtils.readLunarPlus();
        assertEquals(0xFFAA00, plus.getPlusColor().getColor());
        assertTrue(plus.getPlusHidden());
    }

    @Test
    void aLunarPlusColorNoLongerOfferedFallsBackToTheDefaultButStaysHidden() {
        FileUtils.writeLunarPlus(UpdateLunarPlusColorRequest.newBuilder()
                .setPlusColor(LunarPlus.color(0x123456)).setPlusHidden(true).build());
        UpdateLunarPlusColorRequest plus = FileUtils.readLunarPlus();
        assertEquals(LunarPlus.DEFAULT_PLUS, plus.getPlusColor().getColor());
        assertTrue(plus.getPlusHidden());
    }

    @Test
    void aLunarPlusSaveWithoutAColorGetsTheDefault() {
        FileUtils.writeLunarPlus(UpdateLunarPlusColorRequest.newBuilder().setPlusHidden(true).build());
        assertEquals(LunarPlus.DEFAULT_PLUS, FileUtils.readLunarPlus().getPlusColor().getColor());
    }

    @Test
    void aCorruptLunarPlusFileFallsBackToTheDefault() throws IOException {
        write("lunar_plus.bin", (byte) 0x7F, (byte) 0xFF);
        assertEquals(LunarPlus.DEFAULT_PLUS, FileUtils.readLunarPlus().getPlusColor().getColor());
    }

    @Test
    void lunarPlusThatCannotBeSavedIsDropped() throws IOException {
        block("lunar_plus.bin");
        FileUtils.writeLunarPlus(UpdateLunarPlusColorRequest.getDefaultInstance());
        assertTrue(Files.isDirectory(file("lunar_plus.bin")));
    }

    // the old folder next to the game, prometheus/saved/

    @Test
    void legacyFilesAreCopiedOverWithoutReplacingNewerOnes(@TempDir Path legacy) throws IOException {
        Files.write(legacy.resolve("badge.bin"), new byte[]{9});
        Files.write(legacy.resolve("emotes.bin"), new byte[]{1, 2});
        Files.write(legacy.resolve("sprays.bin"), new byte[]{3});
        //already migrated or saved since: kept
        Files.write(file("sprays.bin"), new byte[]{4});

        FileUtils.migrateLegacyFiles(legacy);

        assertArrayEquals(new byte[]{9}, Files.readAllBytes(file("badge.bin")));
        assertArrayEquals(new byte[]{1, 2}, Files.readAllBytes(file("emotes.bin")));
        assertArrayEquals(new byte[]{4}, Files.readAllBytes(file("sprays.bin")));
        assertFalse(Files.exists(file("outfit.bin")));
        //the legacy folder is left as it was
        assertTrue(Files.exists(legacy.resolve("badge.bin")));
    }

    @Test
    void aMissingLegacyFolderIsIgnored(@TempDir Path parent) {
        FileUtils.migrateLegacyFiles(parent.resolve("missing"));
        assertFalse(Files.exists(file("badge.bin")));
    }

    @Test
    void theSaveFolderIsNeverItsOwnLegacyFolder() throws IOException {
        Files.write(file("badge.bin"), new byte[]{1});
        FileUtils.migrateLegacyFiles(Saves.folder());
        assertArrayEquals(new byte[]{1}, Files.readAllBytes(file("badge.bin")));
    }

    @Test
    void aLegacyFileThatCannotBeCopiedIsSkipped(@TempDir Path legacy) throws IOException {
        Files.write(legacy.resolve("badge.bin"), new byte[]{9});
        Files.write(legacy.resolve("emotes.bin"), new byte[]{1});
        //badge.bin can't be created: its parent is a file
        Path folder = Saves.folder();
        Saves.reset();
        Files.delete(folder);
        Files.write(folder, new byte[0]);
        try {
            FileUtils.migrateLegacyFiles(legacy);
        } finally {
            Files.delete(folder);
            Files.createDirectories(folder);
        }
        assertFalse(Files.exists(file("badge.bin")));
    }
}
