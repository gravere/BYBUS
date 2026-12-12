package com.lody.virtual.client.stub;

import java.util.regex.Pattern;

/** Bounded fixed diagnostics: no exception messages, stack traces or web data. */
final class LimbusAppleWebViewDiagnostics {
    private static final Pattern VERSION = Pattern.compile("[0-9]{1,12}(?:\\.[0-9]{1,12}){0,5}");

    private LimbusAppleWebViewDiagnostics() {}

    static int failureCode(int stage, Throwable failure) {
        boolean linkage = false, security = false;
        for (int i = 0; failure != null && i < 8; ++i, failure = failure.getCause()) {
            if ("android.webkit.WebViewFactory$MissingWebViewPackageException".equals(failure.getClass().getName()))
                return stage * 10 + 1;
            if (failure instanceof UnsatisfiedLinkError) return stage * 10 + 2;
            linkage |= failure instanceof LinkageError;
            security |= failure instanceof SecurityException;
        }
        return stage * 10 + (linkage ? 3 : security ? 4 : 5);
    }

    static String version(String input) {
        return input != null && input.length() <= 48 && VERSION.matcher(input).matches() ? input : "unknown";
    }

    /** Inspect in memory only; never retain a console message, source URL or stack. */
    static int scriptFailure(String message) {
        if(message==null)return 0;
        if(message.startsWith("Uncaught SyntaxError:")||message.startsWith("SyntaxError:"))return 1;
        if(message.startsWith("Uncaught ReferenceError:")||message.startsWith("ReferenceError:"))return 2;
        return 0;
    }
}
