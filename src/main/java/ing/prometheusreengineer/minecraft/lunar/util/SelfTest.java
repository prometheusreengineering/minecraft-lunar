package ing.prometheusreengineer.minecraft.lunar.util;

import com.google.protobuf.Descriptors;
import com.google.protobuf.Message;
import com.google.protobuf.RpcCallback;
import com.google.protobuf.RpcChannel;
import com.google.protobuf.RpcController;
import com.lunarclient.websocket.badge.v1.BadgeService;
import com.lunarclient.websocket.badge.v1.EquipBadgeRequest;
import com.lunarclient.websocket.cosmetic.v2.CosmeticService;
import com.lunarclient.websocket.cosmetic.v2.CreateOutfitRequest;
import com.lunarclient.websocket.cosmetic.v2.DeleteOutfitRequest;
import com.lunarclient.websocket.cosmetic.v2.EquippedCosmetic;
import com.lunarclient.websocket.cosmetic.v2.Outfit;
import com.lunarclient.websocket.cosmetic.v2.OutfitTree;
import com.lunarclient.websocket.cosmetic.v2.SelectOutfitRequest;
import com.lunarclient.websocket.cosmetic.v2.UpdateLogoColorRequest;
import com.lunarclient.websocket.cosmetic.v2.UpdateLunarPlusColorRequest;
import com.lunarclient.websocket.cosmetic.v2.UpdateOutfitRequest;
import com.lunarclient.websocket.emote.v1.EmoteService;
import com.lunarclient.websocket.emote.v1.EquippedEmote;
import com.lunarclient.websocket.emote.v1.UpdateEquippedEmotesRequest;
import com.lunarclient.websocket.emote.v1.UseEmoteRequest;
import com.lunarclient.websocket.spray.v1.EquippedSpray;
import com.lunarclient.websocket.spray.v1.SprayService;
import com.lunarclient.websocket.spray.v1.UpdateEquippedSpraysRequest;
import com.lunarclient.websocket.spray.v1.UseSprayRequest;
import ing.prometheusreengineer.minecraft.log.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * CI only: with {@code -Dprometheus.lunar.selftest=write}, makes the changes a player makes in Lunar's menus (an
 * outfit, its selection, the logo and Lunar+ colors, a badge, emotes and sprays) through Lunar's own service stubs, so
 * our overwritten methods save them, and checks that the staff mods come back after Lunar locks them. With
 * {@code read}, on the next launch, checks that what the first launch saved is what the logins restored, then deletes
 * the outfit. Without the property it does nothing. Everything it does is logged under the {@code selftest} topic, and
 * {@code lunar_check.py} reads those lines.
 */
public final class SelfTest {
    private static final Log log = Log.get("lunar", "selftest");

    public static final String PROPERTY = "prometheus.lunar.selftest";
    static final String OUTFIT = "Prometheus CI";
    static final int BADGE = 3;
    static final int EMOTE = 5;
    static final int OTHER_EMOTE = 7;
    static final int SPRAY = 2;
    static final int LOGO = LunarPlus.WHITE_LOGO;
    static final int PLUS = LunarPlus.PLUS_COLORS.get(1).getColor();

    //how long lunar may take to run a reply on its main thread, and to start its staff mods: the logins come while the
    //game is still loading, which on a ci runner's software rendering takes minutes, and replies wait for it
    static long replyMillis = 180000;
    static long staffModsMillis = 180000;

    private static boolean started;

    private SelfTest() {}

    /** Called by the cosmetics login: starts the self test the property asks for, once, on its own daemon thread. */
    public static synchronized void start() {
        String mode = System.getProperty(PROPERTY);
        if (started || mode == null) {
            return;
        }
        started = true;

        Services services = Services.lunar();
        Thread thread = new Thread(() -> run(mode, services), "Prometheus - Self Test");
        thread.setDaemon(true);
        thread.start();
    }

    /** Lunar's service stubs, or whatever tests put in their place. */
    static final class Services {
        final CosmeticService.Interface cosmetics;
        final EmoteService.Interface emotes;
        final SprayService.Interface sprays;
        final BadgeService.Interface badges;
        final Supplier<List<StaffMods.StaffMod>> staffMods;

        Services(CosmeticService.Interface cosmetics, EmoteService.Interface emotes, SprayService.Interface sprays,
                 BadgeService.Interface badges, Supplier<List<StaffMods.StaffMod>> staffMods) {
            this.cosmetics = cosmetics;
            this.emotes = emotes;
            this.sprays = sprays;
            this.badges = badges;
            this.staffMods = staffMods;
        }

        /** Lunar's own stubs: our mixins overwrote their methods, so a call that reaches the channel wasn't. */
        static Services lunar() {
            RpcChannel channel = SelfTest::reachedServer;
            return new Services(CosmeticService.newStub(channel), EmoteService.newStub(channel),
                    SprayService.newStub(channel), BadgeService.newStub(channel), () -> StaffMods.found);
        }
    }

    static void reachedServer(Descriptors.MethodDescriptor method, RpcController controller, Message request,
                              Message prototype, RpcCallback<Message> callback) {
        log.warn("self test: %s went to the server, the patch didn't answer it", method.getFullName());
    }

    static void run(String mode, Services services) {
        try {
            if ("write".equals(mode)) write(services);
            else if ("read".equals(mode)) read(services);
            else log.warn("self test: unknown mode '%s', expected write or read", mode);
        } catch (Throwable e) {
            log.error("self test: failed", e);
        }
    }

    static void write(Services services) throws InterruptedException {
        Answers replies = new Answers(4);

        //an outfit with two cosmetics, selected as the default
        services.cosmetics.createOutfit(null, CreateOutfitRequest.newBuilder().setName(OUTFIT).build(), replies.callback());
        Outfit outfit = null;
        for (Outfit saved : FileUtils.readOutfits()) {
            if (saved.getName().equals(OUTFIT)) outfit = saved;
        }
        if (outfit == null) {
            log.warn("self test: the outfit wasn't saved");
            return;
        }
        outfit = outfit.toBuilder()
                .addCosmetics(EquippedCosmetic.newBuilder().setCosmeticId(1))
                .addCosmetics(EquippedCosmetic.newBuilder().setCosmeticId(2))
                .build();
        services.cosmetics.updateOutfit(null, UpdateOutfitRequest.newBuilder().setOutfit(outfit).build(), null);
        OutfitTree tree = OutfitTree.newBuilder().setDefaultOutfitId(outfit.getId()).build();
        services.cosmetics.selectOutfit(null, SelectOutfitRequest.newBuilder().setOutfitTree(tree).build(), replies.callback());

        //the logo, then a lunar+ color, then the plus hidden with that color, as lunar sends it
        services.cosmetics.updateLogoColor(null, UpdateLogoColorRequest.newBuilder().setLogoColor(LunarPlus.color(LOGO)).build(), null);
        UpdateLunarPlusColorRequest plus = UpdateLunarPlusColorRequest.newBuilder().setPlusColor(LunarPlus.color(PLUS)).build();
        services.cosmetics.updateLunarPlusColor(null, plus, null);
        services.cosmetics.updateLunarPlusColor(null, plus.toBuilder().setPlusHidden(true).build(), null);

        services.badges.equipBadge(null, EquipBadgeRequest.newBuilder().setBadgeId(BADGE).build(), null);
        services.emotes.updateEquippedEmotes(null, UpdateEquippedEmotesRequest.newBuilder()
                .addEquippedEmotes(EquippedEmote.newBuilder().setEmoteId(EMOTE).setSlotNumber(0))
                .addEquippedEmotes(EquippedEmote.newBuilder().setEmoteId(OTHER_EMOTE).setSlotNumber(1))
                .build(), null);
        services.sprays.updateEquippedSprays(null, UpdateEquippedSpraysRequest.newBuilder()
                .addEquippedSprays(EquippedSpray.newBuilder().setSprayId(SPRAY).setSlotNumber(0))
                .build(), null);
        services.emotes.useEmote(null, UseEmoteRequest.newBuilder().setEmoteId(EMOTE).build(), replies.callback());
        services.sprays.useSpray(null, UseSprayRequest.newBuilder().setSprayId(SPRAY).build(), replies.callback());

        if (replies.await()) log.info("self test: %d replies ran on %s", replies.count, replies.threads());
        else log.warn("self test: %d of %d replies never ran", replies.latch.getCount(), replies.count);

        relockStaffMods(services);
        log.info("self test: write done");
    }

    /** Locks every staff mod the way a disconnect does, and checks each comes back. */
    static void relockStaffMods(Services services) throws InterruptedException {
        long deadline = System.currentTimeMillis() + staffModsMillis;
        List<StaffMods.StaffMod> staffMods = services.staffMods.get();
        while (staffMods == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(250);
            staffMods = services.staffMods.get();
        }
        if (staffMods == null || staffMods.isEmpty()) {
            log.warn("self test: staff mods never started, nothing to lock");
            return;
        }

        try {
            long locked = System.currentTimeMillis();
            for (StaffMods.StaffMod staffMod : staffMods) {
                staffMod.setter.invoke(staffMod.instance, false);
            }
            //they're re-applied every second; a busy runner gets ten
            long until = locked + 10000;
            while (!allAvailable(staffMods) && System.currentTimeMillis() < until) {
                Thread.sleep(50);
            }
            if (allAvailable(staffMods)) {
                log.info("self test: locked %d staff mod(s), unlocked again within %d ms", staffMods.size(),
                        System.currentTimeMillis() - locked);
            } else {
                log.warn("self test: locked %d staff mod(s), still locked after 10 s: %s", staffMods.size(), locked(staffMods));
            }
        } catch (ReflectiveOperationException e) {
            log.error("self test: could not lock the staff mods", e);
        }
    }

    /** The names of the staff mods still locked, from lombok's getName(). */
    private static String locked(List<StaffMods.StaffMod> staffMods) throws ReflectiveOperationException {
        List<String> names = new ArrayList<>();
        for (StaffMods.StaffMod staffMod : staffMods) {
            if (!(boolean) staffMod.getter.invoke(staffMod.instance)) {
                names.add(String.valueOf(staffMod.instance.getClass().getMethod("getName").invoke(staffMod.instance)));
            }
        }
        return String.join(", ", names);
    }

    private static boolean allAvailable(List<StaffMods.StaffMod> staffMods) throws ReflectiveOperationException {
        for (StaffMods.StaffMod staffMod : staffMods) {
            if (!(boolean) staffMod.getter.invoke(staffMod.instance)) return false;
        }
        return true;
    }

    static void read(Services services) throws InterruptedException {
        List<String> wrong = new ArrayList<>();

        //lunar's default outfit is there too, so look for ours by name
        List<Outfit> outfits = FileUtils.readOutfits();
        Outfit outfit = null;
        for (Outfit saved : outfits) {
            if (saved.getName().equals(OUTFIT)) outfit = saved;
        }
        if (outfit == null || outfit.getCosmeticsCount() != 2) {
            wrong.add("outfits " + names(outfits));
        } else if (!FileUtils.readOutfitTree(outfits).getDefaultOutfitId().equals(outfit.getId())) {
            wrong.add("selected outfit");
        }
        if (FileUtils.readLogoColor().getColor() != LOGO) wrong.add("logo " + LunarPlus.hex(FileUtils.readLogoColor().getColor()));
        UpdateLunarPlusColorRequest plus = FileUtils.readLunarPlus();
        if (plus.getPlusColor().getColor() != PLUS || !plus.getPlusHidden()) {
            wrong.add("lunar+ " + LunarPlus.hex(plus.getPlusColor().getColor()) + (plus.getPlusHidden() ? " (hidden)" : ""));
        }
        if (FileUtils.readBadge() != BADGE) wrong.add("badge " + FileUtils.readBadge());
        List<EquippedEmote> emotes = FileUtils.readEquippedEmotes();
        if (emotes.size() != 2 || emotes.get(0).getEmoteId() != EMOTE || emotes.get(1).getEmoteId() != OTHER_EMOTE) {
            wrong.add(emotes.size() + " emote(s)");
        }
        List<EquippedSpray> sprays = FileUtils.readEquippedSprays();
        if (sprays.size() != 1 || sprays.get(0).getSprayId() != SPRAY) wrong.add(sprays.size() + " spray(s)");

        if (wrong.isEmpty()) log.info("self test: saves restored");
        else log.warn("self test: saves not restored: %s", String.join(", ", wrong));

        if (outfit != null) {
            Answers replies = new Answers(1);
            services.cosmetics.deleteOutfit(null, DeleteOutfitRequest.newBuilder().setOutfitId(outfit.getId()).build(), replies.callback());
            if (!replies.await()) log.warn("self test: the outfit delete's reply never ran");
        }
        log.info("self test: read done");
    }

    private static String names(List<Outfit> outfits) {
        List<String> names = new ArrayList<>();
        for (Outfit outfit : outfits) names.add("'" + outfit.getName() + "' (" + outfit.getCosmeticsCount() + ")");
        return names.toString();
    }

    /** Counts the replies Lunar runs for us, and on which threads. */
    private static final class Answers {
        final int count;
        final CountDownLatch latch;
        private final List<String> threads = new ArrayList<>();

        Answers(int count) {
            this.count = count;
            this.latch = new CountDownLatch(count);
        }

        <T> RpcCallback<T> callback() {
            return response -> {
                synchronized (threads) {
                    String name = Thread.currentThread().getName();
                    if (!threads.contains(name)) threads.add(name);
                }
                latch.countDown();
            };
        }

        boolean await() throws InterruptedException {
            return latch.await(replyMillis, TimeUnit.MILLISECONDS);
        }

        String threads() {
            synchronized (threads) {
                return String.join(", ", threads);
            }
        }
    }
}
