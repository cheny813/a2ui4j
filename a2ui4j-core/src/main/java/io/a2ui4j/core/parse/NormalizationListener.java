package io.a2ui4j.core.parse;

/** normalize 修复动作的观测回调：宿主实现本接口即可感知解析器做过的每一处自动修复。 */
@FunctionalInterface
public interface NormalizationListener {

    /** 每发生一次修复回调一次。 */
    void onFix(NormalizationFix fix);
}
