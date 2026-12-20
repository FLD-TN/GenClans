package com.dex.genclans.config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * One-off, owner 20/12/2026: alliances reopen with at most 1 ally. In the server's {@code config.yml}, inside
 * {@code ally:}, only the untouched old defaults change: {@code enabled: false} -> true, {@code max: 5} -> 1, and
 * {@code friendly: false} is added when missing. Any other value was set by hand and stays. The file before the change
 * is copied to {@code old-configs/ally-2026-12-20/config.yml}; a marker file makes it run once, so closing alliances
 * again later ({@code enabled: false}) is kept.
 */
public final class AllyOpenMigration {

    static final String MARKER = "ally-open-2026-12-20.done";

    private AllyOpenMigration() {
    }

    public static void run(File dataFolder, Logger logger) {
        File config = new File(dataFolder, Settings.FILE);
        File oldDir = new File(dataFolder, YamlFiles.OLD_DIR);
        File marker = new File(oldDir, MARKER);
        if (marker.exists()) return;
        try {
            if (config.isFile()) {
                List<String> lines = Files.readAllLines(config.toPath(), StandardCharsets.UTF_8);
                List<String> out = migrate(lines);
                if (!out.equals(lines)) {
                    File backup = new File(oldDir, "ally-2026-12-20/" + Settings.FILE);
                    Files.createDirectories(backup.getParentFile().toPath());
                    Files.copy(config.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    Files.write(config.toPath(), out, StandardCharsets.UTF_8);
                    logger.info("config.yml: mở liên minh (ally.enabled true, ally.max 1, ally.friendly false); bản cũ ở "
                            + YamlFiles.OLD_DIR + "/ally-2026-12-20/" + Settings.FILE);
                }
            }
            Files.createDirectories(oldDir.toPath());
            Files.writeString(marker.toPath(), "GenClans: liên minh mở lại 20/12/2026\n", StandardCharsets.UTF_8);
        } catch (IOException ex) {
            logger.warning("config.yml: could not open alliances (" + ex.getMessage() + "), edit ally: by hand");
        }
    }

    /** The lines with the {@code ally:} block migrated (same list content when nothing applies). */
    static List<String> migrate(List<String> lines) {
        List<String> out = new ArrayList<>(lines.size() + 3);
        boolean inAlly = false;
        boolean hasFriendly = false;
        int pvpAt = -1;
        int end = -1;
        for (String line : lines) {
            boolean topLevel = !line.isEmpty() && !Character.isWhitespace(line.charAt(0)) && !line.startsWith("#");
            if (topLevel) {
                if (inAlly && end < 0) end = out.size();
                inAlly = line.matches("ally:\\s*(#.*)?");
            }
            if (inAlly && !topLevel) {
                String t = line.trim();
                if (line.matches(" {2}enabled:\\s*false\\s*")) line = "  enabled: true";
                else if (line.matches(" {2}max:\\s*5\\s*")) line = "  max: 1";
                if (line.startsWith("  friendly:")) hasFriendly = true;
                if (line.startsWith("  pvp:") && pvpAt < 0) pvpAt = out.size();
                if (t.startsWith("# Tạm đóng liên minh (chủ server 30/11/2026)")) {
                    line = "  # Liên minh (mở lại 20/12/2026). false = không có lệnh /clan ally, nút / menu đồng minh,"
                            + " chat đồng minh;";
                }
            }
            out.add(line);
        }
        boolean sawAlly = false;
        for (String line : lines) if (line.matches("ally:\\s*(#.*)?")) sawAlly = true;
        if (!sawAlly || hasFriendly) return out;
        int at = pvpAt >= 0 ? pvpAt : end >= 0 ? end : out.size();
        // the friendly comment + key go just before pvp (or at the end of the block)
        while (pvpAt >= 0 && at > 0 && out.get(at - 1).trim().startsWith("#")) at--;
        out.addAll(at, List.of(
                "  # false = đồng minh chỉ có chat + menu đồng minh; 2 bang vẫn đánh nhau, raid nhau, độc lập trong mọi sự kiện",
                "  # (bom, trụ, buff, bùa, Cứ Điểm...). true = đồng minh được tính như phe mình ở các chỗ đó",
                "  friendly: false"));
        return out;
    }
}
