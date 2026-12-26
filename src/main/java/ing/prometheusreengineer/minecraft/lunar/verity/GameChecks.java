package ing.prometheusreengineer.minecraft.lunar.verity;

import com.google.protobuf.Descriptors;
import com.google.protobuf.Message;
import com.google.protobuf.RpcCallback;
import com.google.protobuf.RpcChannel;
import com.google.protobuf.RpcController;
import com.lunarclient.websocket.badge.v1.BadgeService;
import com.lunarclient.websocket.badge.v1.EquipBadgeRequest;
import com.lunarclient.websocket.cosmetic.v2.CosmeticService;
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
import com.lunarclient.websocket.cosmetic.v2.UpdateLunarPlusColorRequest;
import com.lunarclient.websocket.cosmetic.v2.UpdateOutfitRequest;
import com.lunarclient.websocket.emote.v1.EmoteService;
import com.lunarclient.websocket.emote.v1.EquippedEmote;
import com.lunarclient.websocket.emote.v1.UpdateEquippedEmotesRequest;
import com.lunarclient.websocket.emote.v1.UseEmoteRequest;
import com.lunarclient.websocket.emote.v1.UseEmoteResponse;
import com.lunarclient.websocket.spray.v1.EquippedSpray;
import com.lunarclient.websocket.spray.v1.SprayService;
import com.lunarclient.websocket.spray.v1.UpdateEquippedSpraysRequest;
import com.lunarclient.websocket.spray.v1.UseSprayRequest;
import com.lunarclient.websocket.spray.v1.UseSprayResponse;
import ing.prometheusreengineer.minecraft.lunar.util.LunarPlus;
import ing.prometheusreengineer.minecraft.lunar.util.StaffMods;
import ing.prometheusreengineer.minecraft.util.os.OS;
import ing.prometheusreengineer.verity.api.Verity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * The patch, checked inside a running Lunar Client by <a href="https://github.com/prometheusreengineering/verity">Verity</a>;
 * a no-op in any game Verity didn't launch. The game is signed in to a recorded session of Lunar's servers
 * (minecraft-lunar-data), so Lunar logs in to its services by itself, which starts these checks.
 * <p>
 * They call Lunar's own service stubs, as its menus do. The first launch makes a player's changes (an outfit, its
 * selection, the logo and Lunar+ colors, a badge, emotes and sprays) and locks the staff mods; the second, in the same
 * folders, checks what the logins restore. That none of Lunar's own calls reached its servers is checked outside the game,
 * from what reached the replay (verity.yml).
 */
public final class GameChecks {
    private static final String OUTFIT = "Prometheus CI";
    private static final int BADGE = 3;
    private static final int EMOTE = 5;
    private static final int OTHER_EMOTE = 7;
    private static final int SPRAY = 2;
    private static final int LOGO = LunarPlus.WHITE_LOGO;
    private static final int PLUS = LunarPlus.PLUS_COLORS.get(1).getColor();

    //the logins come while the game is still loading, which on a ci runner's software rendering takes minutes, and lunar
    //runs replies on its main thread, after that
    private static final long TIMEOUT_SECONDS = 180;
    private static final String THREAD = "prometheus-verity-checks";

    private static boolean started;

    private GameChecks() {}

    /** Lunar's own stubs, in a class of their own so only games Verity launched make them. */
    private static final class Stubs {
        private static final RpcChannel SERVER = GameChecks::reachedServer;
        static final CosmeticService.Interface COSMETICS = CosmeticService.newStub(SERVER);
        static final EmoteService.Interface EMOTES = EmoteService.newStub(SERVER);
        static final SprayService.Interface SPRAYS = SprayService.newStub(SERVER);
        static final BadgeService.Interface BADGES = BadgeService.newStub(SERVER);
    }

    /** Starts the checks once, when Verity launched the game; called by the cosmetics login. */
    public static synchronized void start() {
        if (started || !Verity.isActive()) return;
        started = true;
        Thread thread = new Thread(() -> {
            try {
                run(Integer.getInteger("verity.launch", 1));
            } catch (Exception | LinkageError e) {
                Verity.fail("in-game checks", e);
            } finally {
                problems();
                Coverage.dump();
                Verity.finish();
            }
        }, THREAD);
        thread.setDaemon(true);
        thread.start();
    }

    private static void run(int launch) throws Exception {
        Verity.pass("Lunar signed in to the recorded session and logged in to its cosmetics");
        LoginResponse cosmetics = answer(callback -> Stubs.COSMETICS.login(null, LoginRequest.getDefaultInstance(), callback));
        com.lunarclient.websocket.emote.v1.LoginResponse emotes = answer(callback ->
                Stubs.EMOTES.login(null, com.lunarclient.websocket.emote.v1.LoginRequest.getDefaultInstance(), callback));
        com.lunarclient.websocket.spray.v1.LoginResponse sprays = answer(callback ->
                Stubs.SPRAYS.login(null, com.lunarclient.websocket.spray.v1.LoginRequest.getDefaultInstance(), callback));
        com.lunarclient.websocket.badge.v1.LoginResponse badges = answer(callback ->
                Stubs.BADGES.login(null, com.lunarclient.websocket.badge.v1.LoginRequest.getDefaultInstance(), callback));
        check("every cosmetic unlocked", cosmetics.getHasAllCosmeticsFlag() && cosmetics.getArtistTools());
        check("every emote unlocked", emotes.getHasAllEmotesFlag());
        check("every spray unlocked", sprays.getHasAllSpraysFlag());
        check("every badge unlocked", badges.getHasAllBadgesFlag());
        check("Lunar+ granted, with a logo color", cosmetics.getPlusColor().getColor() != 0 && cosmetics.hasLogoColor());
        if (launch == 1) {
            write();
            staffMods();
        } else {
            read(cosmetics, emotes, sprays, badges);
        }
    }

    private static void check(String name, boolean passed) {
        if (passed) Verity.pass(name);
        else Verity.fail(name, "see lunar.log");
    }

    private static void write() throws Exception {
        //an outfit with two cosmetics, selected as the default
        CreateOutfitResponse created = answer(callback ->
                Stubs.COSMETICS.createOutfit(null, CreateOutfitRequest.newBuilder().setName(OUTFIT).build(), callback));
        Outfit outfit = created.getOutfit().toBuilder()
                .addCosmetics(EquippedCosmetic.newBuilder().setCosmeticId(1))
                .addCosmetics(EquippedCosmetic.newBuilder().setCosmeticId(2))
                .build();
        Stubs.COSMETICS.updateOutfit(null, UpdateOutfitRequest.newBuilder().setOutfit(outfit).build(), null);
        OutfitTree tree = OutfitTree.newBuilder().setDefaultOutfitId(outfit.getId()).build();
        SelectOutfitResponse selected = answer(callback ->
                Stubs.COSMETICS.selectOutfit(null, SelectOutfitRequest.newBuilder().setOutfitTree(tree).build(), callback));
        check("creating an outfit and selecting it", created.getStatus() == CreateOutfitResponse.Status.STATUS_OK
                && selected.getStatus() == SelectOutfitResponse.Status.STATUS_OK);

        //the logo, then a lunar+ color, then the plus hidden with that color, as lunar sends it
        Stubs.COSMETICS.updateLogoColor(null, UpdateLogoColorRequest.newBuilder().setLogoColor(LunarPlus.color(LOGO)).build(), null);
        UpdateLunarPlusColorRequest plus = UpdateLunarPlusColorRequest.newBuilder().setPlusColor(LunarPlus.color(PLUS)).build();
        Stubs.COSMETICS.updateLunarPlusColor(null, plus, null);
        Stubs.COSMETICS.updateLunarPlusColor(null, plus.toBuilder().setPlusHidden(true).build(), null);

        Stubs.BADGES.equipBadge(null, EquipBadgeRequest.newBuilder().setBadgeId(BADGE).build(), null);
        Stubs.EMOTES.updateEquippedEmotes(null, UpdateEquippedEmotesRequest.newBuilder()
                .addEquippedEmotes(EquippedEmote.newBuilder().setEmoteId(EMOTE).setSlotNumber(0))
                .addEquippedEmotes(EquippedEmote.newBuilder().setEmoteId(OTHER_EMOTE).setSlotNumber(1))
                .build(), null);
        Stubs.SPRAYS.updateEquippedSprays(null, UpdateEquippedSpraysRequest.newBuilder()
                .addEquippedSprays(EquippedSpray.newBuilder().setSprayId(SPRAY).setSlotNumber(0))
                .build(), null);
        UseEmoteResponse emote = answer(callback ->
                Stubs.EMOTES.useEmote(null, UseEmoteRequest.newBuilder().setEmoteId(EMOTE).build(), callback));
        check("using an emote", emote.getStatus() == UseEmoteResponse.Status.STATUS_OK);
        UseSprayResponse spray = answer(callback ->
                Stubs.SPRAYS.useSpray(null, UseSprayRequest.newBuilder().setSprayId(SPRAY).build(), callback));
        check("using a spray", spray.getStatus() == UseSprayResponse.Status.STATUS_OK);
    }

    /** Locks every staff mod the way a disconnect does, and checks each comes back. */
    private static void staffMods() throws Exception {
        if (!waitFor(TIMEOUT_SECONDS, () -> StaffMods.found != null)) {
            Verity.fail("staff mods found", "not within " + TIMEOUT_SECONDS + " seconds");
            return;
        }
        for (StaffMods.StaffMod staffMod : StaffMods.found) staffMod.setter.invoke(staffMod.instance, false);
        //they're re-applied every second; a busy runner gets ten
        check("staff mods unlocked again after Lunar locks them", waitFor(10, () -> {
            for (StaffMods.StaffMod staffMod : StaffMods.found) {
                if (!(boolean) staffMod.getter.invoke(staffMod.instance)) return false;
            }
            return true;
        }));
    }

    private static void read(LoginResponse cosmetics, com.lunarclient.websocket.emote.v1.LoginResponse emotes,
                             com.lunarclient.websocket.spray.v1.LoginResponse sprays,
                             com.lunarclient.websocket.badge.v1.LoginResponse badges) throws Exception {
        //lunar's default outfit is there too, so look for ours by name
        Outfit outfit = null;
        for (Outfit saved : cosmetics.getOutfitsList()) {
            if (saved.getName().equals(OUTFIT)) outfit = saved;
        }
        check("the outfit is back, and selected", outfit != null && outfit.getCosmeticsCount() == 2
                && cosmetics.getOutfitTree().getDefaultOutfitId().equals(outfit.getId()));
        check("the logo color is back", cosmetics.getLogoColor().getColor() == LOGO);
        check("the Lunar+ color is back, and hidden", cosmetics.getPlusColor().getColor() == PLUS && cosmetics.getPlusHidden());
        check("the badge is back", badges.getEquippedBadgeId() == BADGE);
        check("the emotes are back", emotes.getEquippedEmotesCount() == 2 && emotes.getEquippedEmotes(0).getEmoteId() == EMOTE
                && emotes.getEquippedEmotes(1).getEmoteId() == OTHER_EMOTE);
        check("the spray is back", sprays.getEquippedSpraysCount() == 1 && sprays.getEquippedSprays(0).getSprayId() == SPRAY);
        if (outfit == null) return;

        DeleteOutfitRequest delete = DeleteOutfitRequest.newBuilder().setOutfitId(outfit.getId()).build();
        DeleteOutfitResponse deleted = answer(callback -> Stubs.COSMETICS.deleteOutfit(null, delete, callback));
        LoginResponse after = answer(callback -> Stubs.COSMETICS.login(null, LoginRequest.getDefaultInstance(), callback));
        check("deleting the outfit", deleted.getStatus() == DeleteOutfitResponse.Status.STATUS_OK
                && after.getOutfitsCount() == cosmetics.getOutfitsCount() - 1);
    }

    /** The patch logs whatever it couldn't do. Not being able to download is no fault of its own. */
    private static void problems() {
        List<String> problems = new ArrayList<>();
        try {
            //each game starts a new file
            byte[] log = Files.readAllBytes(OS.getConfigFolder().resolve("logs").resolve("lunar.log"));
            for (String line : new String(log, StandardCharsets.UTF_8).split("\r?\n")) {
                if ((line.contains(" WARN ") || line.contains(" ERROR ")) && !line.contains("downloaded gone.json")) problems.add(line);
            }
        } catch (IOException e) {
            problems.add(e.toString());
        }
        if (problems.isEmpty()) Verity.pass("no problems logged");
        else Verity.fail("no problems logged", String.join("\n", problems));
    }

    /** Our mixins overwrote the stubs' methods, so a call that gets to the channel wasn't answered. */
    private static void reachedServer(Descriptors.MethodDescriptor method, RpcController controller, Message request,
                                      Message prototype, RpcCallback<Message> callback) {
        Verity.fail(method.getFullName() + " answered by the patch", "it went to Lunar's server");
    }

    /** The answer to a call; Lunar has to get it on its own thread, not on the caller's. */
    private static <T> T answer(Consumer<RpcCallback<T>> call) throws Exception {
        AtomicReference<T> answer = new AtomicReference<>();
        AtomicReference<String> thread = new AtomicReference<>();
        CountDownLatch answered = new CountDownLatch(1);
        call.accept(response -> {
            answer.set(response);
            thread.set(Thread.currentThread().getName());
            answered.countDown();
        });
        if (!answered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) throw new IllegalStateException("a call was never answered");
        if (THREAD.equals(thread.get())) throw new IllegalStateException("answered on the caller's thread, not Lunar's");
        return answer.get();
    }

    private static boolean waitFor(long seconds, Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(seconds);
        while (System.currentTimeMillis() < deadline) {
            if (condition.call()) return true;
            Thread.sleep(100);
        }
        return false;
    }
}
