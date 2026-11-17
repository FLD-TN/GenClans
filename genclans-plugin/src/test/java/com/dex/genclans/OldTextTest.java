package com.dex.genclans;

import com.dex.genclans.config.YamlFiles;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Texts a release replaced: a server line still holding the old text reads the jar's new one, hand edits stay. */
class OldTextTest {

    @Test
    void untouchedOldTextReadsNewHandEditedStays() throws Exception {
        File f = Files.createTempFile("cfg", ".yml").toFile();
        f.deleteOnExit();
        Files.writeString(f.toPath(), "vault:\n  title: 'Kho clan | %clan%'\nother: 'Event'\n", StandardCharsets.UTF_8);
        YamlConfiguration yaml = YamlFiles.load(f, new ByteArrayInputStream(
                "vault:\n  title: 'Kho bang | %clan%'\nother: 'Sự kiện'\n".getBytes(StandardCharsets.UTF_8)),
                Logger.getAnonymousLogger());
        yaml.set("other", "Của tôi");
        Method m = YamlFiles.class.getDeclaredMethod("dropOldText", YamlConfiguration.class, java.io.InputStream.class,
                Logger.class);
        m.setAccessible(true);
        m.invoke(null, yaml, new ByteArrayInputStream(
                "vault:\n  title: 'Kho clan | %clan%'\nother: 'Event'\n".getBytes(StandardCharsets.UTF_8)),
                Logger.getAnonymousLogger());
        assertEquals("Kho bang | %clan%", YamlFiles.string(yaml, "vault.title", ""));
        assertEquals("Của tôi", YamlFiles.string(yaml, "other", ""));
    }
}
