package io.a2ui4j.core.format;

import io.a2ui4j.core.A2uiValidationException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * 容错型增量 JSON 读取器：从未完结的缓冲里提取已完整闭合的 JSON 值。
 *
 * <p>扫描规则（增量字符串修复策略）：
 * <ul>
 *   <li>顶层值与顶层数组的直接元素一旦闭合即可提取产出，其余内层值只能随父值一起产出；</li>
 *   <li>字符串内的大括号与方括号不参与结构计数（转义正确处理）；字符串只在 JSON 值
 *       内部追踪——缓冲顶层出现裸引号视为杂讯而非字符串起点；</li>
 *   <li>缓冲顶层与顶层数组内的非结构字符（逗号、markdown 围栏反引号、散文）一律视为
 *       杂讯跳过，因此围栏包裹无需显式剥离；</li>
 *   <li>结构不匹配的闭合括号视为杂讯跳过；</li>
 *   <li>终态扫描（{@link #drainFinal()}）要求所有已开启的值闭合，未完结即抛错。</li>
 * </ul>
 *
 * <p>本类为包私有实现件，供 {@link DirectJsonParser} 与流式会话共用。
 */
final class PartialJsonReader {

    private final StringBuilder buf = new StringBuilder();
    /** 已产出边界：此偏移之前的内容均已提取完毕。 */
    private int consumed = 0;
    /** 下一个待扫字符偏移。 */
    private int scanPos = 0;
    private boolean inString = false;
    private boolean escaped = false;
    /** 结构栈：true=数组，false=对象。 */
    private final Deque<Boolean> stack = new ArrayDeque<>();
    /** 每个已开启值的起始偏移，与 stack 同步进退。 */
    private final Deque<Integer> starts = new ArrayDeque<>();

    /** 追加一段新到内容。 */
    void append(String chunk) {
        if (chunk != null && !chunk.isEmpty()) {
            buf.append(chunk);
        }
    }

    /** 扫描并返回新近完整闭合、可产出的 JSON 值（原始文本）。未闭合值静默等待。 */
    List<String> drainComplete() {
        return scan(false);
    }

    /**
     * 终态扫描：返回全部可产出值；若仍有未闭合的值或字符串则抛错——
     * 对应「块内 JSON 必须整体闭合」的编译契约。
     */
    List<String> drainFinal() {
        List<String> out = scan(true);
        if (!stack.isEmpty() || inString) {
            throw new A2uiValidationException(
                    "Direct JSON 块在闭合时仍有未完结的 JSON 值（深度 " + stack.size() + "）");
        }
        return out;
    }

    private List<String> scan(boolean finalScan) {
        List<String> out = new ArrayList<>();
        while (scanPos < buf.length()) {
            char c = buf.charAt(scanPos);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                scanPos++;
                continue;
            }
            boolean inTopArrayBeforePop = stack.size() == 1 && Boolean.TRUE.equals(stack.peek());
            if (c == '"' && !stack.isEmpty()) {
                // 字符串状态只在 JSON 值内部追踪；顶层裸引号是杂讯
                inString = true;
                escaped = false;
                scanPos++;
                continue;
            }
            if (c == '{' || c == '[') {
                starts.push(scanPos);
                stack.push(c == '[');
                scanPos++;
                continue;
            }
            if (c == '}' || c == ']') {
                boolean isArrayClose = c == ']';
                if (stack.isEmpty() || isArrayClose != stack.peek()) {
                    scanPos++; // 深度外或结构不匹配的闭合括号 → 杂讯
                    continue;
                }
                stack.pop();
                int start = starts.pop();
                scanPos++;
                boolean insideTopArray = stack.size() == 1 && Boolean.TRUE.equals(stack.peek());
                if (stack.isEmpty()) {
                    // 顶层值完成；若其内部元素已被逐个产出则跳过整体产出
                    if (consumed <= start) {
                        out.add(buf.substring(start, scanPos));
                    }
                    consumed = scanPos;
                } else if (insideTopArray) {
                    // 顶层数组的直接元素完成
                    out.add(buf.substring(start, scanPos));
                    consumed = scanPos;
                }
                continue;
            }
            scanPos++; // 其余字符：结构内部的内容或杂讯，均跳过
        }
        return out;
    }
}
