package io.a2ui4j.core;

/** 载荷未通过 A2UI v1.0 线协议契约校验时抛出。 */
public class A2uiValidationException extends A2uiException {

    public A2uiValidationException(String message) {
        super("VALIDATION_ERROR", message);
    }

    public A2uiValidationException(String message, Throwable cause) {
        super("VALIDATION_ERROR", message, cause);
    }
}
