package ing.prometheusreengineer.minecraft.lunar.mixin.com.lunarclient.websocket.cosmetic.v2;

import com.google.protobuf.RpcCallback;
import com.google.protobuf.RpcController;
import com.google.protobuf.Timestamp;
import com.lunarclient.common.v1.Color;
import com.lunarclient.websocket.cosmetic.v2.CosmeticService;
import com.lunarclient.websocket.cosmetic.v2.CreateOutfitRequest;
import com.lunarclient.websocket.cosmetic.v2.CreateOutfitResponse;
import com.lunarclient.websocket.cosmetic.v2.DeleteOutfitRequest;
import com.lunarclient.websocket.cosmetic.v2.DeleteOutfitResponse;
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
import ing.prometheusreengineer.minecraft.lunar.util.FileUtils;
import ing.prometheusreengineer.minecraft.lunar.util.LegacyCosmetics;
import ing.prometheusreengineer.minecraft.lunar.util.LunarPlus;
import ing.prometheusreengineer.minecraft.lunar.util.Replies;
import ing.prometheusreengineer.minecraft.lunar.util.StaffMods;
import ing.prometheusreengineer.minecraft.lunar.verity.GameChecks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

import java.util.List;

import static ing.prometheusreengineer.minecraft.lunar.util.ServiceLog.log;

@Mixin(value = CosmeticService.Stub.class, remap = false)
public class MixinCosmeticService$Stub {
    @Overwrite
    public void login(RpcController rpcController, LoginRequest loginRequest, RpcCallback<LoginResponse> rpcCallback) {
        //lunar is fully loaded by the time it logs in, so this is a safe place to look for its staff mods
        StaffMods.unlock();
        LegacyCosmetics.update();

        //load saved outfits from file
        List<Outfit> outfits = FileUtils.readOutfits();
        OutfitTree outfitTree = FileUtils.readOutfitTree(outfits);
        Color logoColor = FileUtils.readLogoColor();
        UpdateLunarPlusColorRequest lunarPlus = FileUtils.readLunarPlus();

        //create our own response
        LoginResponse response = LoginResponse.newBuilder()
                .setHasAllCosmeticsFlag(true)
                .setArtistTools(true)
                .addAllOutfits(outfits)
                .setOutfitTree(outfitTree)
                //lunar draws our logo in this color, black when it's missing
                .setLogoColor(logoColor)
                .setSelectedLogoColor(logoColor)
                .addAllAvailableLogoColors(LunarPlus.LOGO_COLORS)
                //a plus color makes us lunar+ (cloth cloaks included), even while the plus itself is hidden
                .setPlusColor(lunarPlus.getPlusColor())
                .setPlusHidden(lunarPlus.getPlusHidden())
                .addAllAvailableLunarPlusColors(LunarPlus.PLUS_COLORS)
                .build();

        //let lunar handle the rest
        Replies.reply(rpcCallback, response);
        log.info("cosmetics login: unlocked all, artist tools on, lunar+ %s%s, logo %s, restored %d outfit(s)",
                LunarPlus.hex(lunarPlus.getPlusColor().getColor()), lunarPlus.getPlusHidden() ? " (hidden)" : "",
                LunarPlus.hex(logoColor.getColor()), outfits.size());

        //ci only, does nothing in a game verity didn't launch
        GameChecks.start();
    }

    @Overwrite
    public void createOutfit(RpcController rpcController, CreateOutfitRequest createOutfitRequest, RpcCallback<CreateOutfitResponse> rpcCallback) {
        long now = System.currentTimeMillis();
        Timestamp timestamp = Timestamp.newBuilder()
                .setSeconds(now / 1000)
                .setNanos((int) (now % 1000) * 1000000)
                .build();

        //create our own outfit
        Outfit outfit = Outfit.newBuilder()
                .setId(FileUtils.randomUuid())
                .setName(createOutfitRequest.getName())
                .setCreatedAt(timestamp)
                .setUpdatedAt(timestamp)
                .build();

        //save outfit to file
        List<Outfit> outfits = FileUtils.readOutfits();
        outfits.add(outfit);
        FileUtils.writeOutfits(outfits);
        log.info("outfit '%s': created, %d outfit(s) saved", outfit.getName(), outfits.size());

        //create our own response
        CreateOutfitResponse response = CreateOutfitResponse.newBuilder()
                .setStatus(CreateOutfitResponse.Status.STATUS_OK)
                .setOutfit(outfit)
                .build();

        //let lunar handle the rest
        Replies.reply(rpcCallback, response);
    }

    @Overwrite
    public void updateOutfit(RpcController rpcController, UpdateOutfitRequest updateOutfitRequest, RpcCallback<UpdateOutfitResponse> rpcCallback) {
        Outfit outfit = updateOutfitRequest.getOutfit();

        //replace the outfit with the same id, or add it if we don't have it
        List<Outfit> outfits = FileUtils.readOutfits();
        boolean replaced = false;
        for (int i = 0; i < outfits.size(); i++) {
            if (outfits.get(i).getId().equals(outfit.getId())) {
                outfits.set(i, outfit);
                replaced = true;
            }
        }
        if (!replaced) {
            outfits.add(outfit);
        }

        //save outfits to file
        FileUtils.writeOutfits(outfits);
        log.info("outfit '%s': %s with %d cosmetic(s), saved", outfit.getName(), replaced ? "updated" : "added", outfit.getCosmeticsCount());
    }

    @Overwrite
    public void deleteOutfit(RpcController rpcController, DeleteOutfitRequest deleteOutfitRequest, RpcCallback<DeleteOutfitResponse> rpcCallback) {
        //remove outfit from file, along with any references to it
        List<Outfit> outfits = FileUtils.readOutfits();
        OutfitTree outfitTree = FileUtils.readOutfitTree(outfits);
        String deleted = null;
        for (int i = outfits.size() - 1; i >= 0; i--) {
            if (outfits.get(i).getId().equals(deleteOutfitRequest.getOutfitId())) {
                deleted = outfits.remove(i).getName();
            }
        }
        FileUtils.writeOutfits(outfits);
        FileUtils.writeOutfitTree(FileUtils.fixOutfitTree(outfitTree, outfits));
        if (deleted == null)
            log.warn("outfit delete: not among the %d saved outfit(s), nothing deleted", outfits.size());
        else log.info("outfit '%s': deleted, %d outfit(s) left", deleted, outfits.size());

        //create our own response
        DeleteOutfitResponse response = DeleteOutfitResponse.newBuilder()
                .setStatus(DeleteOutfitResponse.Status.STATUS_OK)
                .build();

        //let lunar handle the rest
        Replies.reply(rpcCallback, response);
    }

    @Overwrite
    public void selectOutfit(RpcController rpcController, SelectOutfitRequest selectOutfitRequest, RpcCallback<SelectOutfitResponse> rpcCallback) {
        //save outfit tree to file
        FileUtils.writeOutfitTree(selectOutfitRequest.getOutfitTree());
        log.info("outfit selection: saved");

        //create our own response
        SelectOutfitResponse response = SelectOutfitResponse.newBuilder()
                .setStatus(SelectOutfitResponse.Status.STATUS_OK)
                .build();

        //let lunar handle the rest
        Replies.reply(rpcCallback, response);
    }

    @Overwrite
    public void updateLogoColor(RpcController rpcController, UpdateLogoColorRequest updateLogoColorRequest, RpcCallback<UpdateLogoColorResponse> rpcCallback) {
        //save logo color to file
        FileUtils.writeLogoColor(updateLogoColorRequest.getLogoColor());
        log.info("logo color %s: equipped, saved", LunarPlus.hex(updateLogoColorRequest.getLogoColor().getColor()));
    }

    @Overwrite
    public void updateLunarPlusColor(RpcController rpcController, UpdateLunarPlusColorRequest updateLunarPlusColorRequest, RpcCallback<UpdateLunarPlusColorResponse> rpcCallback) {
        //save lunar+ color and visibility to file, lunar sends its current color along when hiding the plus
        FileUtils.writeLunarPlus(updateLunarPlusColorRequest);
        if (updateLunarPlusColorRequest.getPlusHidden()) log.info("lunar+ plus: hidden, saved");
        else log.info("lunar+ color %s: equipped, saved", LunarPlus.hex(updateLunarPlusColorRequest.getPlusColor().getColor()));
    }
}
