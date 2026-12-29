package dev.anvilcraft.rg.api.client;

import dev.anvilcraft.rg.RollingGate;
import dev.anvilcraft.rg.api.RGEnvironment;
import dev.anvilcraft.rg.api.RGRule;
import dev.anvilcraft.rg.api.RGRuleManager;
import dev.anvilcraft.rg.api.event.RGRuleChangeEvent;
import lombok.Getter;
import net.neoforged.fml.config.IConfigSpec;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.fml.loading.moddiscovery.ModFileInfo;
import net.neoforged.fml.loading.progress.ProgressMeter;
import net.neoforged.fml.loading.progress.StartupNotificationManager;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforgespi.language.ModFileScanData;
import org.jetbrains.annotations.NotNull;

import java.lang.annotation.ElementType;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * ClientRGRuleManager类是RGRuleManager的子类，专门用于客户端环境
 * 它通过继承RGRuleManager类并指定环境为客户端，来管理客户端特定的规则
 */
public class ClientRGRuleManager extends RGRuleManager {

    public static final String ANNOTATION_NAME = "L" + RGClientRules.class.getName().replace(".", "/") + ";";

    @Getter
    private final Map<RGRule<?>, ModConfigSpec.ConfigValue<?>> configValueMap = new LinkedHashMap<>();

    @Getter
    private final Map<String, ModConfigSpec> specMap = new LinkedHashMap<>();

    /**
     * 初始化ClientRGRuleManager对象，设置命名空间和环境
     *
     * @param namespace 命名空间，用于区分不同的规则管理器实例
     */
    public ClientRGRuleManager(String namespace) {
        super(namespace, RGEnvironment.CLIENT);
    }

    public void compileContent() throws ClassNotFoundException {
        ProgressMeter meter = StartupNotificationManager.addProgressBar("Load Server Rules", LoadingModList.get().getModFiles().size());
        for (ModFileInfo modFile : LoadingModList.get().getModFiles()) {
            meter.increment();
            @SuppressWarnings("UnstableApiUsage") ModFileScanData scanData = modFile.getFile().getScanResult();
            for (ModFileScanData.AnnotationData annotation : scanData.getAnnotations()) {
                if (annotation.annotationType().getDescriptor().equals(ANNOTATION_NAME) && annotation.targetType() == ElementType.TYPE) {
                    String memberName = annotation.memberName();
                    Class<?> clazz = Class.forName(memberName);
                    String modId = (String) annotation.annotationData().get("value");
                    if (modId == null) modId = RollingGate.MODID;
                    this.register(clazz, modId);
                }
            }
        }
        StartupNotificationManager.popBar(meter);
        this.initModConfigSpecs();
    }

    public void initModConfigSpecs() {
        Map<String, ModConfigSpec.Builder> builders = new LinkedHashMap<>();
        for (Map.Entry<String, RGRule<?>> entry : this.rules.entrySet()) {
            String key = entry.getKey();
            RGRule<?> rule = entry.getValue();
            String namespace = rule.namespace();
            ModConfigSpec.Builder builder = builders.getOrDefault(namespace, new ModConfigSpec.Builder());
            ModConfigSpec.ConfigValue<?> spec;
            Class<?> type = rule.codec().clazz();
            if (rule.categories().length >= 1) {
                builder.push(rule.categories()[0]);
            }
            if (type == Boolean.class) {
                spec = builder.define(rule.name(), (boolean) rule.defaultValue());
            } else if (java.util.List.class.isAssignableFrom(type)) {
                //noinspection unchecked
                java.util.List<String> defaults = (java.util.List<String>) rule.defaultValue();
                spec = builder.defineListAllowEmpty(
                    rule.name(),
                    () -> new java.util.ArrayList<>(defaults != null ? defaults : java.util.List.of()),
                    () -> "",
                    o -> o instanceof String
                );
            } else if (rule.onlyAllowed()) {
                spec = builder.defineInList(key, rule.defaultValue(), rule.getTypedAllowed());
            } else if (type == Float.class || type == Double.class) {
                double defVal = ((Number) rule.defaultValue()).doubleValue();
                double minVal = ((Number) RGRule.getRuleMin(rule.min(), rule.codec())).doubleValue();
                double maxVal = ((Number) RGRule.getRuleMax(rule.max(), rule.codec())).doubleValue();
                spec = builder.defineInRange(rule.name(), defVal, minVal, maxVal);
            } else if (type == Byte.class || type == Short.class || type == Integer.class) {
                int defVal = ((Number) rule.defaultValue()).intValue();
                int minVal = ((Number) RGRule.getRuleMin(rule.min(), rule.codec())).intValue();
                int maxVal = ((Number) RGRule.getRuleMax(rule.max(), rule.codec())).intValue();
                spec = builder.defineInRange(rule.name(), defVal, minVal, maxVal);
            } else if (type == Long.class) {
                long defVal = ((Number) rule.defaultValue()).longValue();
                long minVal = ((Number) RGRule.getRuleMin(rule.min(), rule.codec())).longValue();
                long maxVal = ((Number) RGRule.getRuleMax(rule.max(), rule.codec())).longValue();
                spec = builder.defineInRange(rule.name(), defVal, minVal, maxVal);
            } else {
                spec = builder.define(key, rule.defaultValue());
            }
            if (rule.categories().length >= 1) {
                builder.pop();
            }
            configValueMap.put(rule, spec);
            builders.put(namespace, builder);
        }
        for (Map.Entry<String, ModConfigSpec.Builder> entry : builders.entrySet()) {
            ModConfigSpec.Builder builder = entry.getValue();
            ModConfigSpec spec = builder.build();
            specMap.put(entry.getKey(), spec);
        }
    }

    /**
     * Safely coerces a raw NightConfig / ModConfigSpec value (e.g. Double for TOML floats,
     * Integer/Long for TOML ints, List&lt;?&gt; for TOML string arrays) into the rule's exact Java type.
     */
    @SuppressWarnings("unchecked")
    public static <T> T coerceConfigValue(@NotNull RGRule<T> rule, Object raw) {
        if (raw == null) {
            return rule.defaultValue();
        }
        Class<T> target = rule.codec().clazz();
        if (target == Boolean.class) {
            return (T) (raw instanceof Boolean b ? b : Boolean.valueOf(raw.toString()));
        }
        if (target == Byte.class) {
            return (T) Byte.valueOf(raw instanceof Number n ? n.byteValue() : Byte.parseByte(raw.toString()));
        }
        if (target == Short.class) {
            return (T) Short.valueOf(raw instanceof Number n ? n.shortValue() : Short.parseShort(raw.toString()));
        }
        if (target == Integer.class) {
            return (T) Integer.valueOf(raw instanceof Number n ? n.intValue() : Integer.parseInt(raw.toString()));
        }
        if (target == Long.class) {
            return (T) Long.valueOf(raw instanceof Number n ? n.longValue() : Long.parseLong(raw.toString()));
        }
        if (target == Float.class) {
            return (T) Float.valueOf(raw instanceof Number n ? n.floatValue() : Float.parseFloat(raw.toString()));
        }
        if (target == Double.class) {
            return (T) Double.valueOf(raw instanceof Number n ? n.doubleValue() : Double.parseDouble(raw.toString()));
        }
        if (java.util.List.class.isAssignableFrom(target)) {
            if (raw instanceof java.util.List<?> list) {
                java.util.List<String> out = new java.util.ArrayList<>(list.size());
                for (Object item : list) {
                    if (item != null) {
                        out.add(item.toString());
                    }
                }
                return (T) out;
            }
            return (T) rule.codec().decode(raw.toString());
        }
        if (target == String.class) {
            return (T) raw.toString();
        }
        return target.isInstance(raw) ? target.cast(raw) : rule.codec().decode(raw.toString());
    }

    /**
     * Converts a typed rule value into the TOML-native representation expected by its {@link ModConfigSpec.ConfigValue}.
     */
    public static Object toConfigSpecValue(@NotNull RGRule<?> rule, Object typedValue) {
        if (typedValue == null) return null;
        Class<?> type = rule.codec().clazz();
        if ((type == Float.class || type == Double.class) && typedValue instanceof Number n) {
            return n.doubleValue();
        }
        if ((type == Byte.class || type == Short.class || type == Integer.class) && typedValue instanceof Number n) {
            return n.intValue();
        }
        if (type == Long.class && typedValue instanceof Number n) {
            return n.longValue();
        }
        if (java.util.List.class.isAssignableFrom(type) && typedValue instanceof java.util.List<?> list) {
            return new java.util.ArrayList<>(list);
        }
        return typedValue;
    }

    private <T> void applyConfigValue(@NotNull RGRule<T> rule, @NotNull ModConfigSpec.ConfigValue<?> configValue) {
        Object raw = null;
        try {
            raw = configValue.get();
            T coerced = coerceConfigValue(rule, raw);
            rule.setFieldValue(rule.codec().encode(coerced));
        } catch (Exception e) {
            RollingGate.LOGGER.warn(
                "Failed to apply client rule '{}:{}' (raw={} [{}]): {}; keeping default value.",
                rule.namespace(),
                rule.name(),
                raw,
                raw == null ? "null" : raw.getClass().getName(),
                e.getMessage()
            );
        }
    }

    @Override
    public void reInit() {
        for (Map.Entry<RGRule<?>, ModConfigSpec.ConfigValue<?>> entry : this.configValueMap.entrySet()) {
            RGRule<?> key = entry.getKey();
            ModConfigSpec spec = this.specMap.get(key.namespace());
            if (spec == null || !spec.isLoaded()) {
                continue;
            }
            this.applyConfigValue(key, entry.getValue());
        }
    }

    /**
     * Re-initializes only the client rules belonging to the given loaded {@link IConfigSpec}.
     */
    public void reInit(@NotNull IConfigSpec targetSpec) {
        if (!(targetSpec instanceof ModConfigSpec loadedSpec) || !loadedSpec.isLoaded()) {
            return;
        }
        for (Map.Entry<RGRule<?>, ModConfigSpec.ConfigValue<?>> entry : this.configValueMap.entrySet()) {
            RGRule<?> key = entry.getKey();
            ModConfigSpec spec = this.specMap.get(key.namespace());
            if (spec != loadedSpec || !spec.isLoaded()) {
                continue;
            }
            this.applyConfigValue(key, entry.getValue());
        }
    }

    @SuppressWarnings("unchecked")
    public void writeConfigValue(@NotNull RGRule<?> rule, Object typedValue) {
        ModConfigSpec.ConfigValue<Object> configValue = (ModConfigSpec.ConfigValue<Object>) this.configValueMap.get(rule);
        ModConfigSpec spec = this.specMap.get(rule.namespace());
        if (configValue == null || spec == null || !spec.isLoaded()) return;
        Object converted = toConfigSpecValue(rule, typedValue);
        if (converted != null && !converted.equals(configValue.get())) {
            configValue.set(converted);
            saveSpecSafely(spec);
        }
    }

    /**
     * Persists all currently loaded client {@link ModConfigSpec}s to disk.
     */
    public void saveAllSpecs() {
        for (ModConfigSpec spec : this.specMap.values()) {
            if (spec != null && spec.isLoaded()) {
                saveSpecSafely(spec);
            }
        }
    }

    private static void saveSpecSafely(@NotNull ModConfigSpec spec) {
        try {
            spec.save();
        } catch (NullPointerException | UnsupportedOperationException ignored) {
            // In-memory configs without a backing file (e.g. unit tests) cannot be flushed to disk.
        }
    }

    @SuppressWarnings("unused")
    public <T> void onRuleChange(RGRule<?> rule, Object oldValue, Object newValue) {
        this.writeConfigValue(rule, newValue);
    }

    /**
     * Updates a client rule to a new typed value, fires {@link RGRuleChangeEvent.Client},
     * and persists the change to the underlying {@link ModConfigSpec.ConfigValue}.
     */
    public <T> void setRuleValue(RGRule<T> rule, T newValue) {
        rule.setFieldValue(rule.codec().encode(newValue));
        T actual = rule.getValue();
        this.writeConfigValue(rule, actual);
    }

    /**
     * Resets a single client rule back to its default value.
     */
    @SuppressWarnings("unchecked")
    public <T> void resetRule(RGRule<T> rule) {
        T def = rule.defaultValue();
        if (def instanceof java.util.List<?> list) {
            def = (T) new java.util.ArrayList<>(list);
        }
        this.setRuleValue(rule, def);
    }

    public <T> void loadSuccess() {
        for (RGRule<?> rule : this.configValueMap.keySet()) {
            @SuppressWarnings("unchecked")
            RGRuleChangeEvent<T> event = new RGRuleChangeEvent.Client<>((RGRule<T>) rule, (T) rule.defaultValue(), (T) rule.getValue());
            NeoForge.EVENT_BUS.post(event);
        }
    }
}

