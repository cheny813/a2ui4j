package io.a2ui4j.core;

/** a2ui4j 所有异常的基类。子类错误码与官方 SDK 的错误码保持一致，便于跨 SDK 诊断。 */
public class A2uiException extends RuntimeException {

    private final String code;

    public A2uiException(String code, String message) {
        super(message);
        this.code = code;
    }

    public A2uiException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    /** 稳定的诊断码字符串，与官方各 SDK 实现共享同一套取值。 */
    public String code() {
        return code;
    }
}
