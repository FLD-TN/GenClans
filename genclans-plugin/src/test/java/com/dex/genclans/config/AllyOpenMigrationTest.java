package com.dex.genclans.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Owner 20/12/2026: alliances reopen with max 1, only untouched old defaults change, once. */
class AllyOpenMigrationTest {

    @TempDir
    File dir;

    private static final List<String> OLD = List.of(
            "chat: x",
            "ally:",
            "  # Tạm đóng liên minh (chủ server 30/11/2026): false = không có lệnh /clan ally, nút / menu đồng minh, chat đồng minh;",
            "  enabled: false",
            "  max: 5",
            "  request-seconds: 300",
            "  # true = thành viên 2 bang đồng minh vẫn đánh nhau được",
            "  pvp: false",
            "  chat-format: 'x'",
            "",
            "vault:",
            "  enabled: false",
            "  max: 5");

    @Test
    void untouchedDefaultsChange() {
        List<String> out = AllyOpenMigration.migrate(OLD);
        assertTrue(out.contains("  enabled: true"));
        assertTrue(out.contains("  max: 1"));
        assertTrue(out.contains("  friendly: false"));
        // friendly goes before pvp's comment, the vault block is never touched
        assertTrue(out.indexOf("  friendly: false") < out.indexOf("  # true = thành viên 2 bang đồng minh vẫn đánh nhau được"));
        assertEquals(List.of("vault:", "  enabled: false", "  max: 5"), out.subList(out.size() - 3, out.size()));
    }

    @Test
    void handValuesStay() {
        List<String> in = List.of("ally:", "  enabled: true", "  max: 3", "  friendly: true", "  pvp: false");
        assertEquals(in, AllyOpenMigration.migrate(in));
    }

    @Test
    void runsOnceWithBackup() throws Exception {
        File config = new File(dir, "config.yml");
        Files.write(config.toPath(), OLD, StandardCharsets.UTF_8);
        AllyOpenMigration.run(dir, Logger.getAnonymousLogger());
        assertTrue(Files.readAllLines(config.toPath()).contains("  max: 1"));
        assertTrue(new File(dir, "old-configs/ally-2026-12-20/config.yml").isFile());
        // the owner closes alliances again: a later start keeps it
        Files.write(config.toPath(), OLD, StandardCharsets.UTF_8);
        AllyOpenMigration.run(dir, Logger.getAnonymousLogger());
        assertFalse(Files.readAllLines(config.toPath()).contains("  max: 1"));
    }
}
