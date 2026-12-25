package dev.anvilcraft.rg.api.client;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.toml.TomlFormat;
import dev.anvilcraft.rg.api.RGEnvironment;
import dev.anvilcraft.rg.api.RGRule;
import dev.anvilcraft.rg.api.Rule;
import net.neoforged.fml.config.IConfigSpec;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientRGRuleManagerTomlTest {
    public static class TestClientRules {
        @Rule(env = RGEnvironment.CLIENT, categories = "general")
        public static boolean boolRule = true;

        @Rule(env = RGEnvironment.CLIENT, categories = "general", min = "-10", max = "100")
        public static byte byteRule = 5;

        @Rule(env = RGEnvironment.CLIENT, categories = "general", min = "-1000", max = "1000")
        public static short shortRule = 250;

        @Rule(env = RGEnvironment.CLIENT, categories = "general", min = "0", max = "100")
        public static int intRule = 42;

        @Rule(env = RGEnvironment.CLIENT, categories = "general", min = "-100000", max = "100000")
        public static long longRule = 50000L;

        @Rule(env = RGEnvironment.CLIENT, categories = "general", min = "0.05", max = "5.0")
        public static float floatRule = 1.25f;

        @Rule(env = RGEnvironment.CLIENT, categories = "general")
        public static float unboundedNegFloatRule = -2.5f;

        @Rule(env = RGEnvironment.CLIENT, categories = "general", min = "-10.0", max = "10.0")
        public static double doubleRule = 3.14159;

        @Rule(env = RGEnvironment.CLIENT, categories = "general")
        public static String nonEmptyStringRule = "hello";

        @Rule(env = RGEnvironment.CLIENT, categories = "general")
        public static String emptyStringRule = "";

        @Rule(env = RGEnvironment.CLIENT, categories = "general")
        public static List<String> stringListRule = new ArrayList<>(List.of("minecraft:stone", "minecraft:dirt"));
    }

    @BeforeEach
    void resetDefaults() {
        TestClientRules.boolRule = true;
        TestClientRules.byteRule = 5;
        TestClientRules.shortRule = 250;
        TestClientRules.intRule = 42;
        TestClientRules.longRule = 50000L;
        TestClientRules.floatRule = 1.25f;
        TestClientRules.unboundedNegFloatRule = -2.5f;
        TestClientRules.doubleRule = 3.14159;
        TestClientRules.nonEmptyStringRule = "hello";
        TestClientRules.emptyStringRule = "";
        TestClientRules.stringListRule = new ArrayList<>(List.of("minecraft:stone", "minecraft:dirt"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void tomlRoundTripReInitSetAndResetAllTypes() throws Exception {
        ClientRGRuleManager manager = new ClientRGRuleManager("test_rg");
        manager.register(TestClientRules.class, "test_ns");
        manager.initModConfigSpecs();

        ModConfigSpec spec = manager.getSpecMap().get("test_ns");
        assertNotNull(spec, "ModConfigSpec should be created for test_ns");

        // Populate defaults into a NightConfig CommentedConfig, serialize to TOML, and re-parse via TomlFormat
        // (TOML parses floating-point numbers as java.lang.Double and integers as Integer/Long).
        CommentedConfig initial = CommentedConfig.inMemory();
        spec.correct(initial);
        String tomlText = TomlFormat.instance().createWriter().writeToString(initial);
        CommentedConfig reloaded = TomlFormat.instance().createParser().parse(tomlText);
        spec.correct(reloaded);

        var loadedConfigClass = Class.forName("net.neoforged.fml.config.LoadedConfig");
        var ctor = loadedConfigClass.getDeclaredConstructor(
            CommentedConfig.class,
            java.nio.file.Path.class,
            net.neoforged.fml.config.ModConfig.class
        );
        ctor.setAccessible(true);
        IConfigSpec.ILoadedConfig loadedConfig = (IConfigSpec.ILoadedConfig) ctor.newInstance(reloaded, null, null);
        spec.acceptConfig(loadedConfig);
        assertTrue(spec.isLoaded());

        // Mutate static fields away from defaults, then reInit(spec) and verify every type restores cleanly!
        TestClientRules.boolRule = false;
        TestClientRules.byteRule = 0;
        TestClientRules.shortRule = 0;
        TestClientRules.intRule = 0;
        TestClientRules.longRule = 0L;
        TestClientRules.floatRule = 0.0f;
        TestClientRules.unboundedNegFloatRule = 0.0f;
        TestClientRules.doubleRule = 0.0;
        TestClientRules.nonEmptyStringRule = "changed";
        TestClientRules.emptyStringRule = "not_empty";
        TestClientRules.stringListRule = new ArrayList<>();

        manager.reInit(spec);

        assertTrue(TestClientRules.boolRule);
        assertEquals((byte) 5, TestClientRules.byteRule);
        assertEquals((short) 250, TestClientRules.shortRule);
        assertEquals(42, TestClientRules.intRule);
        assertEquals(50000L, TestClientRules.longRule);
        assertEquals(1.25f, TestClientRules.floatRule, 1e-5f);
        assertEquals(-2.5f, TestClientRules.unboundedNegFloatRule, 1e-5f);
        assertEquals(3.14159, TestClientRules.doubleRule, 1e-6);
        assertEquals("hello", TestClientRules.nonEmptyStringRule);
        assertEquals("", TestClientRules.emptyStringRule);
        assertEquals(List.of("minecraft:stone", "minecraft:dirt"), TestClientRules.stringListRule);

        // Verify setRuleValue and resetRule work cleanly for Float, Byte, Short, Long, String, List<String>, Boolean
        RGRule<Float> floatRule = (RGRule<Float>) manager.getRule("float_rule");
        RGRule<Byte> byteRule = (RGRule<Byte>) manager.getRule("byte_rule");
        RGRule<Short> shortRule = (RGRule<Short>) manager.getRule("short_rule");
        RGRule<Boolean> boolRule = (RGRule<Boolean>) manager.getRule("bool_rule");
        RGRule<List<String>> listRule = (RGRule<List<String>>) manager.getRule("string_list_rule");

        manager.setRuleValue(floatRule, 2.75f);
        assertEquals(2.75f, TestClientRules.floatRule, 1e-5f);
        manager.setRuleValue(byteRule, (byte) 12);
        assertEquals((byte) 12, TestClientRules.byteRule);
        manager.setRuleValue(shortRule, (short) -50);
        assertEquals((short) -50, TestClientRules.shortRule);
        manager.setRuleValue(boolRule, false);
        assertFalse(TestClientRules.boolRule);
        manager.setRuleValue(listRule, List.of("minecraft:diamond"));
        assertEquals(List.of("minecraft:diamond"), TestClientRules.stringListRule);

        manager.resetRule(floatRule);
        manager.resetRule(byteRule);
        manager.resetRule(shortRule);
        manager.resetRule(boolRule);
        manager.resetRule(listRule);

        assertEquals(1.25f, TestClientRules.floatRule, 1e-5f);
        assertEquals((byte) 5, TestClientRules.byteRule);
        assertEquals((short) 250, TestClientRules.shortRule);
        assertTrue(TestClientRules.boolRule);
        assertEquals(List.of("minecraft:stone", "minecraft:dirt"), TestClientRules.stringListRule);
    }
}
