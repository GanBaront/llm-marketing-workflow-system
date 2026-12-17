package com.marketing.businessapi.auth;

public final class CredentialRules {
    public static final int MAX_PASSWORD_LENGTH = 72;
    public static final String PASSWORD_HINT =
            "密码限 10–72 位，仅支持英文、数字、半角符号和普通空格，需包含大小写字母、数字和符号";

    private CredentialRules() {}

    static boolean isUsername(String value) {
        return value != null && value.matches("[A-Za-z0-9][A-Za-z0-9_-]{2,31}") && !isPhone(value);
    }

    static boolean isEmail(String value) {
        return value != null && value.matches("[\\x21-\\x7E]+") && value.matches("[^@]+@[^@]+\\.[^@]+");
    }

    private static boolean isPhone(String value) {
        return value != null && value.matches("\\+?[1-9][0-9]{7,14}");
    }

    static boolean isContact(String value) {
        return isEmail(value) || isPhone(value);
    }

    public static boolean isPrintablePassword(String value) {
        return value != null && !value.isBlank() && value.matches("[\\x20-\\x7E]+");
    }

    public static boolean isStrongPassword(String value) {
        return isPrintablePassword(value) && value.length() >= 10 && value.length() <= MAX_PASSWORD_LENGTH
                && value.matches(".*[a-z].*") && value.matches(".*[A-Z].*")
                && value.matches(".*[0-9].*") && value.matches(".*\\p{Punct}.*");
    }
}
