package io.a2ui4j.core.format;

import java.util.List;

/**
 * 流式解析会话：宿主逐块喂入大模型增量输出，会话在块内做增量编译——
 * 收到多少编译多少，未闭合的 JSON 值等待而非报错。
 */
public interface ResponseStream {

    /** 喂入一块增量；返回本次新产出的片段。块内完整闭合的 JSON 值即刻产出。 */
    List<StreamPart> feed(String chunk);

    /**
     * 结束会话：冲刷悬挂文本；若仍有打开的格式块，按终态语义收尾——
     * 块内 JSON 完整则产出，未完结则抛错。
     */
    List<StreamPart> close();

    /** 当前是否处于格式块内部。 */
    boolean isInBlock();
}
