package io.nexuspay.common.api;

public final class ApiConstants {

    public static final String API_V1_PREFIX = "/api/v1";
    public static final String LEDGER_PATH = API_V1_PREFIX + "/ledger";
    public static final String ACCOUNTS_PATH = API_V1_PREFIX + "/accounts";
    public static final String SETTLEMENTS_PATH = API_V1_PREFIX + "/settlements";
    public static final String AUTH_PATH = "/oauth2";
    public static final String PROBLEM_BASE_URI = "https://nexuspay.io/problems/";

    private ApiConstants() {
    }
}
