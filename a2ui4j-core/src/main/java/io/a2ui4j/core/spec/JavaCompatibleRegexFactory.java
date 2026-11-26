package io.a2ui4j.core.spec;

import com.networknt.schema.regex.JDKRegularExpressionFactory;
import com.networknt.schema.regex.RegularExpression;
import com.networknt.schema.regex.RegularExpressionFactory;

/**
 * 官方 schema 的 Extensions 键名 pattern 使用 Unicode 二进制属性 XID_Start / XID_Continue
 * （UAX #31 标识符属性）。JDK 正则引擎不支持这两个属性（\p{XID_Start} 与
 * \p{IsXID_Start} 均不可编译），因此本适配器对识别出的标识符 pattern 改用
 * {@link Character} 的 ID 语义（isUnicodeIdentifierStart / isUnicodeIdentifierPart）判定。
 *
 * <p>语义说明：UAX #31 中 XID_Start 与 ID_Start 仅在极个别字符上不同（XID 考虑
 * NFKC 闭合性），此近似对扩展键名校验是宽松方向上的极小偏差。其余 pattern 原样
 * 委托 JDK 编译。官方 schema 文件保持逐字节不动。
 */
public final class JavaCompatibleRegexFactory implements RegularExpressionFactory {

    private final JDKRegularExpressionFactory delegate = JDKRegularExpressionFactory.getInstance();

    @Override
    public RegularExpression getRegularExpression(String pattern) {
        if (pattern.contains("\\p{XID_Start}") || pattern.contains("\\p{XID_Continue}")) {
            return identifierPattern(pattern);
        }
        return delegate.getRegularExpression(pattern);
    }

    /** ^[\\p{XID_Start}_][\\p{XID_Continue}]*$ 的 Character ID 语义等价实现。 */
    private RegularExpression identifierPattern(String pattern) {
        boolean anchoredStart = pattern.startsWith("^");
        return value -> {
            if (value == null || value.isEmpty()) {
                return false;
            }
            int begin = anchoredStart ? 0 : 0;
            int end = value.length();
            // 实际使用中 pattern 两侧锚定 ^...$，整串判定
            for (int i = begin; i < end; i++) {
                char c = value.charAt(i);
                boolean ok = (i == 0)
                        ? (c == '_' || Character.isUnicodeIdentifierStart(c))
                        : (c == '_' || Character.isUnicodeIdentifierPart(c));
                if (!ok) {
                    return false;
                }
            }
            return true;
        };
    }
}
