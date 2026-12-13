package ing.prometheusreengineer.minecraft.lunar.mixin.com.lunarclient.websocket.cosmetic.v2;

import com.lunarclient.common.v1.Color;
import com.lunarclient.websocket.cosmetic.v2.CreateOutfitRequest;
import com.lunarclient.websocket.cosmetic.v2.CreateOutfitResponse;
import com.lunarclient.websocket.cosmetic.v2.DeleteOutfitRequest;
import com.lunarclient.websocket.cosmetic.v2.DeleteOutfitResponse;
import com.lunarclient.websocket.cosmetic.v2.EquippedCosmetic;
import com.lunarclient.websocket.cosmetic.v2.LoginRequest;
import com.lunarclient.websocket.cosmetic.v2.LoginResponse;
import com.lunarclient.websocket.cosmetic.v2.Outfit;
import com.lunarclient.websocket.cosmetic.v2.OutfitTree;
import com.lunarclient.websocket.cosmetic.v2.SelectOutfitRequest;
import com.lunarclient.websocket.cosmetic.v2.SelectOutfitResponse;
import com.lunarclient.websocket.cosmetic.v2.UpdateLogoColorRequest;
import com.lunarclient.websocket.cosmetic.v2.UpdateLogoColorResponse;
import com.lunarclient.websocket.cosmetic.v2.UpdateLunarPlusColorRequest;
import com.lunarclient.websocket.cosmetic.v2.UpdateLunarPlusColorResponse;
import com.lunarclient.websocket.cosmetic.v2.UpdateOutfitRequest;
import com.lunarclient.websocket.cosmetic.v2.UpdateOutfitResponse;
import ing.prometheusreengineer.minecraft.lunar.util.Capture;
import ing.prometheusreengineer.minecraft.lunar.util.FileUtils;
import ing.prometheusreengineer.minecraft.lunar.util.LunarPlus;
import ing.prometheusreengineer.minecraft.lunar.util.Saves;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The mixin is a plain class until Mixin merges it, so its methods are called here directly. */
class MixinCosmeticServiceTest {
    private final MixinCosmeticService$Stub stub = new MixinCosmeticService$Stub();

    @BeforeEach
    void reset() throws IOException {
        Saves.reset();
    }

    private LoginResponse login() {
        Capture<LoginResponse> callback = new Capture<>();
        stub.login(null, LoginRequest.getDefaultInstance(), callback);
        return callback.only();
    }

    @Test
    void loginUnlocksEverythingWithArtistTools() {
        LoginResponse response = login();
        assertTrue(response.getHasAllCosmeticsFlag());
        assertTrue(response.getArtistTools());
        //lunar unlocks from the flag: no cosmetic is listed
        assertEquals(0, response.getOwnedCosmeticsCount());
    }

    @Test
    void loginRestoresTheSavedOutfitsAndSelection() {
        Outfit first = Outfit.newBuilder().setId(FileUtils.randomUuid()).setName("first").build();
        Outfit second = Outfit.newBuilder().setId(FileUtils.randomUuid()).setName("second")
                .addCosmetics(EquippedCosmetic.newBuilder().setCosmeticId(10)).build();
        FileUtils.writeOutfits(java.util.Arrays.asList(first, second));
        FileUtils.writeOutfitTree(OutfitTree.newBuilder().setDefaultOutfitId(second.getId()).build());

        LoginResponse response = login();
        assertEquals(java.util.Arrays.asList(first, second), response.getOutfitsList());
        assertEquals(second.getId(), response.getOutfitTree().getDefaultOutfitId());
    }

    @Test
    void aFirstLoginGetsTheDefaultOutfitSelected() {
        LoginResponse response = login();
        assertEquals(1, response.getOutfitsCount());
        assertEquals("Prometheus", response.getOutfits(0).getName());
        assertEquals(response.getOutfits(0).getId(), response.getOutfitTree().getDefaultOutfitId());
    }

    @Test
    void loginMakesUsLunarPlusWithEveryColor() {
        LoginResponse response = login();
        //lunar counts a plus color above 0 as a subscription, which also unlocks cloth cloaks
        assertEquals(LunarPlus.DEFAULT_PLUS, response.getPlusColor().getColor());
        assertFalse(response.getPlusHidden());
        assertEquals(LunarPlus.PLUS_COLORS, response.getAvailableLunarPlusColorsList());
    }

    @Test
    void loginSendsTheLogoColorSoTheLogoIsNotBlack() {
        LoginResponse response = login();
        assertEquals(LunarPlus.PINK_LOGO, response.getLogoColor().getColor());
        assertEquals(LunarPlus.PINK_LOGO, response.getSelectedLogoColor().getColor());
        assertEquals(LunarPlus.LOGO_COLORS, response.getAvailableLogoColorsList());
    }

    @Test
    void loginRestoresTheSavedColorsAndHiddenPlus() {
        FileUtils.writeLogoColor(LunarPlus.color(LunarPlus.WHITE_LOGO));
        FileUtils.writeLunarPlus(UpdateLunarPlusColorRequest.newBuilder()
                .setPlusColor(LunarPlus.color(0xFFAA00)).setPlusHidden(true).build());

        LoginResponse response = login();
        assertEquals(LunarPlus.WHITE_LOGO, response.getLogoColor().getColor());
        assertEquals(LunarPlus.WHITE_LOGO, response.getSelectedLogoColor().getColor());
        //still lunar+ while hidden
        assertEquals(0xFFAA00, response.getPlusColor().getColor());
        assertTrue(response.getPlusHidden());
    }

    @Test
    void createdOutfitsGetAnIdAndAreSaved() {
        Capture<CreateOutfitResponse> callback = new Capture<>();
        long before = System.currentTimeMillis() / 1000;
        stub.createOutfit(null, CreateOutfitRequest.newBuilder().setName("new").build(), callback);

        CreateOutfitResponse response = callback.only();
        assertEquals(CreateOutfitResponse.Status.STATUS_OK, response.getStatus());
        Outfit created = response.getOutfit();
        assertEquals("new", created.getName());
        assertTrue(created.hasId());
        assertTrue(created.getCreatedAt().getSeconds() >= before);
        assertEquals(created.getCreatedAt(), created.getUpdatedAt());

        List<Outfit> saved = FileUtils.readOutfits();
        //the default outfit, then ours
        assertEquals(2, saved.size());
        assertEquals(created, saved.get(1));
    }

    @Test
    void updatedOutfitsReplaceTheOneWithTheirIdWithoutAReply() {
        Outfit outfit = FileUtils.readOutfits().get(0);
        Outfit updated = outfit.toBuilder().setName("renamed")
                .addCosmetics(EquippedCosmetic.newBuilder().setCosmeticId(5).setClothCloak(true)).build();

        Capture<UpdateOutfitResponse> callback = new Capture<>();
        stub.updateOutfit(null, UpdateOutfitRequest.newBuilder().setOutfit(updated).build(), callback);

        assertFalse(callback.ran());
        List<Outfit> saved = FileUtils.readOutfits();
        assertEquals(1, saved.size());
        assertEquals(updated, saved.get(0));
    }

    @Test
    void anUpdatedOutfitWeDoNotHaveIsAdded() {
        FileUtils.readOutfits();
        Outfit unknown = Outfit.newBuilder().setId(FileUtils.randomUuid()).setName("unknown").build();
        stub.updateOutfit(null, UpdateOutfitRequest.newBuilder().setOutfit(unknown).build(), new Capture<UpdateOutfitResponse>());

        List<Outfit> saved = FileUtils.readOutfits();
        assertEquals(2, saved.size());
        assertEquals(unknown, saved.get(1));
    }

    @Test
    void deletedOutfitsAreRemovedAlongWithTheirSelection() {
        Outfit kept = FileUtils.readOutfits().get(0);
        Outfit deleted = Outfit.newBuilder().setId(FileUtils.randomUuid()).setName("deleted").build();
        FileUtils.writeOutfits(java.util.Arrays.asList(kept, deleted));
        FileUtils.writeOutfitTree(OutfitTree.newBuilder().setDefaultOutfitId(deleted.getId()).build());

        Capture<DeleteOutfitResponse> callback = new Capture<>();
        stub.deleteOutfit(null, DeleteOutfitRequest.newBuilder().setOutfitId(deleted.getId()).build(), callback);

        assertEquals(DeleteOutfitResponse.Status.STATUS_OK, callback.only().getStatus());
        List<Outfit> saved = FileUtils.readOutfits();
        assertEquals(java.util.Collections.singletonList(kept), saved);
        assertEquals(kept.getId(), FileUtils.readOutfitTree(saved).getDefaultOutfitId());
    }

    @Test
    void deletingAnOutfitWeDoNotHaveStillReplies() {
        List<Outfit> before = FileUtils.readOutfits();
        Capture<DeleteOutfitResponse> callback = new Capture<>();
        stub.deleteOutfit(null, DeleteOutfitRequest.newBuilder().setOutfitId(FileUtils.randomUuid()).build(), callback);

        assertEquals(DeleteOutfitResponse.Status.STATUS_OK, callback.only().getStatus());
        assertEquals(before, FileUtils.readOutfits());
    }

    @Test
    void selectedOutfitsAreSaved() {
        Outfit outfit = FileUtils.readOutfits().get(0);
        OutfitTree tree = OutfitTree.newBuilder().setDefaultOutfitId(outfit.getId())
                .addConditionalOutfits(OutfitTree.ConditionalOutfit.newBuilder().setOutfitId(outfit.getId())).build();

        Capture<SelectOutfitResponse> callback = new Capture<>();
        stub.selectOutfit(null, SelectOutfitRequest.newBuilder().setOutfitTree(tree).build(), callback);

        assertEquals(SelectOutfitResponse.Status.STATUS_OK, callback.only().getStatus());
        assertEquals(tree, FileUtils.readOutfitTree(FileUtils.readOutfits()));
    }

    @Test
    void aPickedLogoColorIsSavedWithoutAReply() {
        Capture<UpdateLogoColorResponse> callback = new Capture<>();
        stub.updateLogoColor(null, UpdateLogoColorRequest.newBuilder()
                .setLogoColor(LunarPlus.color(LunarPlus.WHITE_LOGO)).build(), callback);

        assertFalse(callback.ran());
        assertEquals(LunarPlus.WHITE_LOGO, FileUtils.readLogoColor().getColor());
        assertEquals(LunarPlus.WHITE_LOGO, login().getLogoColor().getColor());
    }

    @Test
    void aPickedPlusColorIsSavedWithoutAReply() {
        Capture<UpdateLunarPlusColorResponse> callback = new Capture<>();
        stub.updateLunarPlusColor(null, UpdateLunarPlusColorRequest.newBuilder()
                .setPlusColor(LunarPlus.color(0x5555FF)).build(), callback);

        assertFalse(callback.ran());
        assertEquals(0x5555FF, login().getPlusColor().getColor());
    }

    @Test
    void hidingThePlusIsSavedWithItsColor() {
        //lunar sends its current color along when hiding the plus
        stub.updateLunarPlusColor(null, UpdateLunarPlusColorRequest.newBuilder()
                .setPlusColor(Color.newBuilder().setColor(0x5555FF)).setPlusHidden(true).build(),
                new Capture<UpdateLunarPlusColorResponse>());

        LoginResponse response = login();
        assertTrue(response.getPlusHidden());
        assertEquals(0x5555FF, response.getPlusColor().getColor());
    }
}
