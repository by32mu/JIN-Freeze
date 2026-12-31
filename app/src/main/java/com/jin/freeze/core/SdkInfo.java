package com.jin.freeze.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 组件页 SDK 扫描结果。
 *
 * <p>只读本地规则和 DEX 类名，不执行 SDK 代码，不联网。
 */
public final class SdkInfo {

    public final String id;
    public final String name;
    /** 已转成中文的分类名：广告 / 统计 / 推送 / 崩溃 / 隐私 / 定位 / 其他。 */
    public final String category;
    /** 已转成中文的细分能力：广告投放 / 广告聚合 / 广告监测 / 归因追踪 等。 */
    public final List<String> capabilities;
    public final String company;
    public final String description;
    /** 命中的依据：类名命中 / 组件归属 / 组件关键词。 */
    public final String evidence;
    /** 当前应用中归属于这个 SDK 的组件数量。 */
    public final int componentCount;
    private final Set<String> components;
    private final java.util.Map<String, String> componentDescriptions;
    private final java.util.Map<String, String> componentEffects;

    public SdkInfo(String id, String name, String category, List<String> capabilities,
                   String company, String description, String evidence, Set<String> components,
                   java.util.Map<String, String> componentDescriptions,
                   java.util.Map<String, String> componentEffects) {
        this.id = id == null ? "" : id;
        this.name = name == null ? "" : name;
        this.category = category == null ? "" : category;
        this.capabilities = capabilities == null
                ? Collections.<String>emptyList()
                : Collections.unmodifiableList(new ArrayList<>(capabilities));
        this.company = company == null ? "" : company;
        this.description = description == null ? "" : description;
        this.evidence = evidence == null ? "" : evidence;
        this.components = components == null
                ? Collections.<String>emptySet()
                : Collections.unmodifiableSet(new HashSet<>(components));
        this.componentDescriptions = componentDescriptions == null
                ? Collections.<String, String>emptyMap()
                : Collections.unmodifiableMap(new java.util.HashMap<>(componentDescriptions));
        this.componentEffects = componentEffects == null
                ? Collections.<String, String>emptyMap()
                : Collections.unmodifiableMap(new java.util.HashMap<>(componentEffects));
        this.componentCount = this.components.size();
    }

    public boolean ownsComponent(String fullClassName) {
        return fullClassName != null && components.contains(fullClassName);
    }

    public String componentDescription(String fullClassName) {
        return fullClassName == null ? "" : componentDescriptions.get(fullClassName);
    }

    public String componentEffect(String fullClassName) {
        return fullClassName == null ? "" : componentEffects.get(fullClassName);
    }

    /** 用于组件页搜索：SDK 名称、分类、细分能力、公司、描述都参与匹配。 */
    public String searchText() {
        StringBuilder sb = new StringBuilder();
        sb.append(name).append(' ').append(category).append(' ').append(company)
                .append(' ').append(description);
        for (String cap : capabilities) {
            if (cap != null) {
                sb.append(' ').append(cap);
            }
        }
        return sb.toString().toLowerCase(Locale.US);
    }

    public boolean matches(String q) {
        return q != null && !q.isEmpty() && searchText().contains(q.toLowerCase(Locale.US));
    }
}