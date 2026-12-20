package com.dex.genclans;

import com.dex.genclans.FakeServer.FakePlayer;
import com.dex.genclans.api.ClanRelation;
import com.dex.genclans.api.event.ClanAllyChangeEvent;
import com.dex.genclans.chat.ChatPrompt;
import com.dex.genclans.clan.AllyService;
import com.dex.genclans.clan.ClanData;
import com.dex.genclans.gui.AllyMenu;
import com.dex.genclans.gui.ConfirmMenu;
import com.dex.genclans.history.HistoryType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** GenClans 0.1.0: alliances and member slots. */
class AllyTest {

    @TempDir
    File dir;
    FakeServer s;
    FakePlayer alice;
    FakePlayer bob;
    FakePlayer carl;
    ClanData alpha;
    ClanData beta;

    @BeforeEach
    void setUp() {
        // alliances are closed by default (ally.enabled: false, 30/11/2026): these tests open them
        com.dex.genclans.config.GenSettings.forceAlliesOpen(true);
        s = new FakeServer(dir);
        alice = s.join("Alice");
        bob = s.join("Bob");
        carl = s.join("Carl");
        alpha = create(alice, "Alpha");
        beta = create(bob, "Beta");
    }

    @AfterEach
    void tearDown() {
        s.close();
        com.dex.genclans.config.GenSettings.forceAlliesOpen(null);
        com.dex.genclans.config.GenSettings.forceAlliesFriendly(null);
    }

    @Test
    void onlyOneAlly() {
        s.clan(alice, "ally", "Beta");
        s.clan(bob, "ally", "accept");
        create(carl, "Gamma");
        s.clan(carl, "ally", "Alpha");
        assertFalse(s.allies.pending(alpha.uuid(), s.manager.of(carl.id).uuid()));
        assertEquals(1, alpha.allies().size());
    }

    private ClanData create(FakePlayer p, String name) {
        s.clan(p, "create");
        assertEquals(ChatPrompt.Result.DONE, s.type(p, name));
        assertInstanceOf(ConfirmMenu.class, p.menu);
        p.click('C');
        return s.manager.of(p.id);
    }

    @Test
    void requestAndAccept() {
        s.clan(alice, "ally", "Beta");
        assertTrue(alice.got("Đã gửi lời mời liên minh"), alice.messages.toString());
        assertTrue(bob.got("muốn liên minh"), bob.messages.toString());
        assertTrue(s.allies.pending(beta.uuid(), alpha.uuid()));

        s.clan(bob, "ally", "accept");
        assertTrue(alpha.allies().contains(beta.uuid()));
        assertTrue(beta.allies().contains(alpha.uuid()));
        assertTrue(alice.got("Đã liên minh với"));
        // ally.friendly false (20/12/2026): the alliance is chat + menu only, gameplay sees outsiders
        assertFalse(s.plugin.service().isAlly(alpha.uuid(), beta.uuid()));
        assertEquals(ClanRelation.NONE, s.plugin.service().relation(alice.id, bob.id));
        assertFalse(s.plugin.service().isFriendly(alice.id, bob.id));
        com.dex.genclans.config.GenSettings.forceAlliesFriendly(true);
        assertTrue(s.plugin.service().isAlly(alpha.uuid(), beta.uuid()));
        assertEquals(ClanRelation.ALLY, s.plugin.service().relation(alice.id, bob.id));
        assertTrue(s.plugin.service().isFriendly(alice.id, bob.id));
        assertEquals(2, FakeServer.EVENTS.stream().filter(e -> e instanceof ClanAllyChangeEvent a && a.formed()).count());
        assertEquals(1, s.db.historyPage(alpha.uuid(), List.of(HistoryType.ALLY_ADD.key()), 0, 5).join().total());
    }

    @Test
    void closedAlliances() {
        com.dex.genclans.config.GenSettings.forceAlliesFriendly(true);
        s.clan(alice, "ally", "Beta");
        s.clan(bob, "ally", "accept");
        assertTrue(s.plugin.service().isAlly(alpha.uuid(), beta.uuid()));
        com.dex.genclans.config.GenSettings.forceAlliesOpen(false);
        // formed alliances count for nothing, the command is closed
        assertFalse(s.plugin.service().isAlly(alpha.uuid(), beta.uuid()));
        assertEquals(ClanRelation.NONE, s.plugin.service().relation(alice.id, bob.id));
        s.clan(alice, "ally", "remove", "Beta");
        assertTrue(alice.got("đang tạm đóng"), alice.messages.toString());
        assertTrue(alpha.allies().contains(beta.uuid()));
    }

    @Test
    void askingBackAccepts() {
        s.clan(alice, "ally", "Beta");
        s.clan(bob, "ally", "Alpha");
        assertTrue(alpha.allies().contains(beta.uuid()));
        assertFalse(s.allies.pending(alpha.uuid(), beta.uuid()));
    }

    @Test
    void rulesAndErrors() {
        s.clan(alice, "ally", "Alpha");
        assertTrue(alice.got("chính bang mình"));
        s.clan(alice, "ally", "Nope");
        assertTrue(alice.got("Không tìm thấy bang hội"));
        s.clan(carl, "ally", "Beta");
        assertTrue(carl.got("Bạn chưa có bang hội"), carl.messages.toString());
        s.clan(alice, "ally", "Beta");
        s.clan(alice, "ally", "Beta");
        assertTrue(alice.got("hãy chờ họ trả lời"));
        s.clan(bob, "ally", "deny");
        assertTrue(alice.got("đã từ chối"));
        assertFalse(alpha.allies().contains(beta.uuid()));
    }

    @Test
    void requestsExpire() {
        s.clan(alice, "ally", "Beta");
        s.now += (s.genSettings.allyRequestSeconds() + 1) * 1000L;
        s.allies.expire();
        assertEquals(AllyService.Result.NO_REQUEST, s.allies.accept(bob.id, alpha));
    }

    @Test
    void removeNeedsConfirmationAndDisbandForgets() {
        s.clan(alice, "ally", "Beta");
        s.clan(bob, "ally", "accept");
        s.clan(alice, "ally", "remove", "Beta");
        assertInstanceOf(ConfirmMenu.class, alice.menu);
        alice.click('C');
        assertFalse(beta.allies().contains(alpha.uuid()));
        assertTrue(bob.got("đã kết thúc"));

        s.clan(alice, "ally", "Beta");
        s.clan(bob, "ally", "accept");
        s.clan(bob, "disband");
        bob.click('C');
        assertTrue(alpha.allies().isEmpty(), "the disbanded clan is gone from its allies");
    }

    @Test
    void allyMenuOpens() {
        s.clan(alice, "ally");
        assertInstanceOf(AllyMenu.class, alice.menu);
    }

    @Test
    void newClansHaveThreeSlotsAndBuyingNeedsAnEconomy() {
        assertEquals(3, alpha.maxMembers());
        assertEquals(100_000_000d, s.genSettings.nextSlotPrice(3), s.genSettings.toString());
        assertEquals(100_000_000_000d, s.genSettings.nextSlotPrice(4));
        assertEquals(-1d, s.genSettings.nextSlotPrice(5));
        s.clan(alice, "nangcap");
        assertTrue(alice.got("Vault"), alice.messages.toString());
        assertEquals(3, alpha.maxMembers());
    }

    @Test
    void allyChatReachesBothClans() {
        s.clan(alice, "ally", "Beta");
        s.clan(bob, "ally", "accept");
        bob.clear();
        s.plugin.genActions().allyChat(alice.player, "xin chào");
        assertTrue(bob.got("xin chào"), bob.messages.toString());
        assertFalse(carl.got("xin chào"));
        // staff with /clanadmin spy on see it with the spy format; spy off or no permission: nothing
        FakeServer.FakePlayer staff = s.join("Staff", "genclans.spy", "genclans.admin");
        s.plugin.genActions().allyChat(alice.player, "bí mật");
        assertFalse(staff.got("bí mật"));
        s.admin(staff.player, "spy");
        s.plugin.genActions().allyChat(alice.player, "bí mật 2");
        assertTrue(staff.got("Giám sát | [Đồng minh]"), staff.messages.toString());
        assertTrue(staff.got("bí mật 2"));
        assertFalse(carl.got("bí mật 2"));
    }
}
