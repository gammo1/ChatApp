package com.example.chatapp;

import android.content.Context;
import android.content.SharedPreferences;

public final class SessionManager {

    private static final String PREF_NAME = "ChatAppSession";
    private static final String KEY_LOGGED_IN = "is_logged_in";
    private static final String KEY_UID = "uid";
    private static final String KEY_USERNAME = "username";
    private static final String KEY_PHONE = "phone";
    private static final String KEY_ACCOUNT_ID = "account_id";

    private SessionManager() {
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public static void saveSession(
            Context context,
            String uid,
            String username,
            String phone
    ) {
        saveSession(context, uid, username, phone, username.toLowerCase(java.util.Locale.ROOT));
    }

    public static void saveSession(Context context, String uid, String username, String phone, String accountId) {
        getPrefs(context).edit()
                .putBoolean(KEY_LOGGED_IN, true)
                .putString(KEY_UID, uid)
                .putString(KEY_USERNAME, username)
                .putString(KEY_PHONE, phone)
                .putString(KEY_ACCOUNT_ID, accountId)
                .apply();
    }

    public static boolean isLoggedIn(Context context) {
        return getPrefs(context).getBoolean(KEY_LOGGED_IN, false)
                && !getUsername(context).trim().isEmpty();
    }

    public static String getUsername(Context context) {
        return getPrefs(context).getString(KEY_USERNAME, "");
    }

    public static String getUsernameLower(Context context) {
        return getPrefs(context).getString(KEY_ACCOUNT_ID, getUsername(context).toLowerCase(java.util.Locale.ROOT));
    }

    public static String getPhone(Context context) {
        return getPrefs(context).getString(KEY_PHONE, "");
    }

    public static String getUid(Context context) {
        return getPrefs(context).getString(KEY_UID, "");
    }

    public static void clearSession(Context context) {
        getPrefs(context).edit().clear().apply();
    }
}
