package io.a2ui4j.catalog;

import io.a2ui4j.core.A2uiException;
import io.a2ui4j.core.spec.ValidationIssue;
import java.util.List;

/** catalog 加载失败或版本不兼容时抛出，错误码与官方 SDK 对齐（CATALOG_ERROR）。 */
public class A2uiCatalogException extends A2uiException {

    private final List<ValidationIssue> issues;

    public A2uiCatalogException(String message) {
        this(message, List.of(), null);
    }

    public A2uiCatalogException(String message, List<ValidationIssue> issues) {
        this(message, issues, null);
    }

    public A2uiCatalogException(String message, Throwable cause) {
        this(message, List.of(), cause);
    }

    private A2uiCatalogException(String message, List<ValidationIssue> issues, Throwable cause) {
        super("CATALOG_ERROR", message, cause);
        this.issues = List.copyOf(issues);
    }

    /** schema 校验的字段级失败明细；非 schema 校验导致的拒绝为空列表。 */
    public List<ValidationIssue> issues() {
        return issues;
    }
}
