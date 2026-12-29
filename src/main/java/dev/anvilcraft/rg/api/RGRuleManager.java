package dev.anvilcraft.rg.api;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.anvilcraft.rg.RollingGate;
import lombok.Setter;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.NotNull;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * RollingGate规则管理器，负责处理和存储规则配置
 */
public class RGRuleManager {
    // Gson实例，用于JSON序列化和反序列化
    public static final Gson GSON;
    // 环境对象，用于确定当前环境（客户端或服务器）
    protected final RGEnvironment environment;
    // 存储规则的映射表
    protected final Map<String, RGRule<?>> rules = new LinkedHashMap<>();
    // 管理器的命名空间
    protected final String managerNamespace;
    // 全局配置文件路径
    protected final Path globalConfigPath;
    // 全局配置映射表
    protected final Map<RGRule<?>, Object> globalConfig = new LinkedHashMap<>();
    // 默认命名空间
    @Setter
    protected String namespace = "rolling_gate";
    // 存储规则类别的列表
    protected final Set<String> categories = new LinkedHashSet<>();

    // 静态代码块，初始化Gson实例
    static {
        GsonBuilder builder = new GsonBuilder();
        // 注册自定义的Gson类型适配器
        for (Map.Entry<String, RGCodec<?>> entry : RGRule.CODECS.entrySet()) {
            RGCodec<?> codec = entry.getValue();
            if (codec.isBuiltIn()) continue;
            builder.registerTypeAdapter(codec.clazz(), codec);
        }
        GSON = builder.setPrettyPrinting().create();
    }

    /**
     * 构造函数，初始化规则管理器
     *
     * @param namespace   命名空间
     * @param environment 环境对象
     */
    public RGRuleManager(String namespace, @NotNull RGEnvironment environment) {
        this.managerNamespace = namespace;
        this.environment = environment;
        Path configDir = FMLPaths.CONFIGDIR.get();
        if (configDir == null) configDir = Path.of("config");
        this.globalConfigPath = configDir.resolve("%s%s.json".formatted(namespace, this.environment.isClient() ? "_client" : ""));
    }

    /**
     * 从配置文件中设置规则，并返回设置的结果
     *
     * @param config 配置文件内容
     * @return 返回设置后的规则映射表
     */
    protected @NotNull Map<RGRule<?>, Object> setSaveRules(@NotNull JsonObject config) {
        Map<RGRule<?>, Object> result = new HashMap<>();
        // 遍历配置文件中的每个规则
        for (Map.Entry<String, JsonElement> entry : config.entrySet()) {
            RGRule<?> rule = this.rules.get(entry.getKey());
            if (rule == null) {
                RollingGate.LOGGER.warn("{}({}) not exist.", entry.getKey(), entry.getValue());
                continue;
            }
            // 设置规则的字段值
            rule.setFieldValue(entry.getValue());
            result.put(rule, rule.getValue());
        }
        return result;
    }

    /**
     * 序列化配置映射表
     *
     * @param configs 配置映射表
     * @return 返回序列化后的配置映射表
     */
    protected @NotNull Map<String, Object> getSerializedConfig(@NotNull Map<RGRule<?>, Object> configs) {
        Map<String, Object> result = new HashMap<>();
        // 遍历配置映射表，序列化每个规则
        for (Map.Entry<RGRule<?>, Object> entry : configs.entrySet()) {
            RGRule<?> key = entry.getKey();
            result.put(key.serialize(), entry.getValue());
        }
        return result;
    }

    /**
     * 重新初始化全局配置
     */
    public @NotNull Map<String, String> getSerializedCurrentRules() {
        Map<String, String> result = new HashMap<>();
        for (Map.Entry<String, RGRule<?>> entry : this.rules.entrySet()) {
            RGRule<?> rule = entry.getValue();
            result.put(entry.getKey(), this.encodeRuleValue(rule));
        }
        return result;
    }

    public void applySerializedRules(@NotNull Map<String, String> rules) {
        for (Map.Entry<String, String> entry : rules.entrySet()) {
            this.applySerializedRule(entry.getKey(), entry.getValue());
        }
    }

    public void applySerializedRule(String ruleKey, String value) {
        RGRule<?> rule = this.rules.get(ruleKey);
        if (rule == null) {
            RollingGate.LOGGER.warn("{}({}) not exist.", ruleKey, value);
            return;
        }
        this.applySerializedRule(rule, value);
    }

    public void resetRulesToDefault() {
        this.globalConfig.clear();
        for (RGRule<?> rule : this.rules.values()) {
            this.setRuleValue(rule, rule.defaultValue());
        }
    }

    private <T> @NotNull String encodeRuleValue(@NotNull RGRule<T> rule) {
        return rule.codec().encode(rule.getValue());
    }

    private <T> void applySerializedRule(@NotNull RGRule<T> rule, String value) {
        this.setRuleValue(rule, rule.codec().decode(value));
    }

    private <T> void setRuleValue(@NotNull RGRule<T> rule, Object value) {
        try {
            rule.field().set(null, rule.type().cast(value));
        } catch (IllegalAccessException e) {
            throw RGRuleException.illegalAccess(rule.name());
        }
    }

    public void reInit() {
        this.globalConfig.clear();
        // 从配置文件中重新加载并设置规则
        this.globalConfig.putAll(this.setSaveRules(ConfigUtil.getOrCreateContent(globalConfigPath)));
    }

    /**
     * 添加规则到管理器
     *
     * @param rule 要添加的规则
     */
    public void addRule(@NotNull RGRule<?> rule) {
        this.rules.put(rule.serialize(), rule);
        // 添加规则的类别到类别列表
        this.categories.addAll(Arrays.asList(rule.categories()));
    }

    /**
     * 根据命名空间和规则类创建规则列表
     *
     * @param namespace 命名空间
     * @param rules     规则类
     * @return 返回创建的规则列表
     */
    private static @NotNull List<RGRule<?>> of(String namespace, @NotNull Class<?> rules) {
        List<RGRule<?>> ruleList = new ArrayList<>();
        // 遍历规则类的每个字段
        for (Field field : rules.getDeclaredFields()) {
            RGRule.checkType(field);
            RGRule<?> rule = RGRule.of(namespace, field);
            if (rule != null) ruleList.add(rule);
        }
        return ruleList;
    }

    /**
     * 注册规则类
     *
     * @param rules 规则类
     */
    public void register(Class<?> rules) {
        this.register(rules, this.namespace);
    }

    /**
     * 注册规则类
     *
     * @param rules     规则类
     * @param namespace 命名空间
     */
    public void register(Class<?> rules, String namespace) {
        // 创建并添加规则到管理器
        RGRuleManager.of(namespace, rules).forEach(this::addRule);
    }

    /**
     * 获取分组翻译键
     *
     * @param category 分组名称
     * @return 返回格式化的分组翻译键字符串
     */
    public @NotNull String getDescriptionCategoryKey(String category) {
        // 使用String.format方法构建描述翻译键，包含命名空间和序列化值
        return "rolling_gate.category.%s".formatted(category);
    }

    /**
     * Returns an unmodifiable view of all registered rules keyed by their serialized name.
     */
    public @NotNull Map<String, RGRule<?>> getRules() {
        return java.util.Collections.unmodifiableMap(this.rules);
    }

    /**
     * Looks up a registered rule by its serialized name.
     */
    public @org.jetbrains.annotations.Nullable RGRule<?> getRule(String serializedName) {
        return this.rules.get(serializedName);
    }

    /**
     * Returns an unmodifiable set of all registered categories.
     */
    public @NotNull Set<String> getCategories() {
        return java.util.Collections.unmodifiableSet(this.categories);
    }

    /**
     * Returns all distinct rule namespaces in deterministic order.
     */
    public @NotNull List<String> getNamespaces() {
        Set<String> seen = new java.util.LinkedHashSet<>();
        for (RGRule<?> rule : this.rules.values()) {
            seen.add(rule.namespace());
        }
        return new ArrayList<>(seen);
    }

    /**
     * Returns all rules belonging to the given namespace.
     */
    public @NotNull List<RGRule<?>> getRulesByNamespace(String targetNamespace) {
        List<RGRule<?>> result = new ArrayList<>();
        for (RGRule<?> rule : this.rules.values()) {
            if (rule.namespace().equals(targetNamespace)) {
                result.add(rule);
            }
        }
        return result;
    }

    /**
     * Returns all distinct categories used by rules in the given namespace.
     */
    public @NotNull List<String> getCategoriesForNamespace(String targetNamespace) {
        Set<String> result = new java.util.LinkedHashSet<>();
        for (RGRule<?> rule : this.rules.values()) {
            if (rule.namespace().equals(targetNamespace)) {
                result.addAll(Arrays.asList(rule.categories()));
            }
        }
        return new ArrayList<>(result);
    }
}
