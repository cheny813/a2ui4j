package io.a2ui4j.core;

/**
 * 不可信输入的防护上限。三项默认值依据：单个信封 1 MiB 已远超常规 UI 树的体积；
 * 5000 个组件足以覆盖大型界面；JSON 嵌套深度取 Jackson 默认上限（1000）之下的保守值。
 * 宿主可按场景通过 withLimits 覆盖。
 */
public record A2uiLimits(int maxBytes, int maxComponents, int maxJsonDepth) {

    public static A2uiLimits defaults() {
        return new A2uiLimits(1 << 20, 5_000, 200);
    }

    public A2uiLimits {
        if (maxBytes <= 0 || maxComponents < 0 || maxJsonDepth <= 0) {
            throw new IllegalArgumentException("limits must be positive (maxComponents may be 0)");
        }
    }
}
