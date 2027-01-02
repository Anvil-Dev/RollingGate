package dev.anvilcraft.rg.api.server;

import dev.anvilcraft.rg.RollingGate;
import dev.anvilcraft.rg.RollingGateServerRules;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class TranslationUtilTest {
    private String originalLanguage;
    private Map<String, Map<String, String>> originalLanguages;

    @BeforeEach
    void saveState() {
        this.originalLanguage = RollingGateServerRules.language;
        this.originalLanguages = new HashMap<>();
        for (Map.Entry<String, Map<String, String>> entry : TranslationUtil.LANGUAGES.entrySet()) {
            this.originalLanguages.put(entry.getKey(), new HashMap<>(entry.getValue()));
        }
        TranslationUtil.LANGUAGES.clear();
    }

    @AfterEach
    void restoreState() {
        RollingGateServerRules.language = this.originalLanguage;
        TranslationUtil.LANGUAGES.clear();
        TranslationUtil.LANGUAGES.putAll(this.originalLanguages);
    }

    @Test
    void loadLanguageKeepsLocalesSeparateAndDecodesUtf8() {
        TranslationUtil.loadLanguage(RollingGate.class, RollingGate.MODID, "zh_cn");
        TranslationUtil.loadLanguage(RollingGate.class, RollingGate.MODID, "en_us");

        Map<String, String> zh = TranslationUtil.LANGUAGES.get("zh_cn");
        Map<String, String> en = TranslationUtil.LANGUAGES.get("en_us");
        assertNotNull(zh, "zh_cn map should be loaded");
        assertNotNull(en, "en_us map should be loaded");

        String key = "rolling_gate.command.reload.success";
        assertEquals("重载成功!", zh.get(key));
        assertEquals("Reload Success!", en.get(key));
        assertNotEquals(zh.get(key), en.get(key));
    }

    @Test
    void transSwitchesFallbackWithServerLanguageAndPreservesArgs() {
        TranslationUtil.loadLanguage(RollingGate.class, RollingGate.MODID, "zh_cn");
        TranslationUtil.loadLanguage(RollingGate.class, RollingGate.MODID, "en_us");

        String key = "rolling_gate.command.root.version";

        RollingGateServerRules.language = "zh_cn";
        MutableComponent zhComp = TranslationUtil.trans(key, "1.2.0");
        TranslatableContents zhContents = assertInstanceOf(TranslatableContents.class, zhComp.getContents());
        assertEquals(key, zhContents.getKey());
        assertEquals("版本: %s", zhContents.getFallback());
        assertEquals("1.2.0", zhContents.getArgs()[0]);

        RollingGateServerRules.language = "en_us";
        MutableComponent enComp = TranslationUtil.trans(key, "1.2.0");
        TranslatableContents enContents = assertInstanceOf(TranslatableContents.class, enComp.getContents());
        assertEquals(key, enContents.getKey());
        assertEquals("Version: %s", enContents.getFallback());
        assertEquals("1.2.0", enContents.getArgs()[0]);

        // Unknown language falls back to en_us
        RollingGateServerRules.language = "fr_fr";
        MutableComponent fallbackComp = TranslationUtil.trans(key, "1.2.0");
        TranslatableContents fallbackContents = assertInstanceOf(TranslatableContents.class, fallbackComp.getContents());
        assertEquals("Version: %s", fallbackContents.getFallback());
    }
}
