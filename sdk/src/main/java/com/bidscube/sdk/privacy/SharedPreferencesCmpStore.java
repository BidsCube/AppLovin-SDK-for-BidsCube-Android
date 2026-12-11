package com.bidscube.sdk.privacy;

import android.content.SharedPreferences;

/**
 * Adapts Android preferences without crashing on a mismatched IAB value type.
 */
public final class SharedPreferencesCmpStore implements CmpPreferenceStore {

    private final SharedPreferences preferences;

    public SharedPreferencesCmpStore(SharedPreferences preferences) {
        this.preferences = preferences;
    }

    @Override
    public boolean contains(String key) {
        return preferences != null && preferences.contains(key);
    }

    @Override
    public String getString(String key) {
        if (!contains(key)) {
            return null;
        }
        try {
            return preferences.getString(key, null);
        } catch (ClassCastException ignored) {
            return null;
        }
    }

    @Override
    public Integer getZeroOrOne(String key) {
        if (!contains(key)) {
            return null;
        }
        try {
            int value = preferences.getInt(key, Integer.MIN_VALUE);
            if (value == 0 || value == 1) {
                return value;
            }
            return null;
        } catch (ClassCastException ignored) {
            String asString = getString(key);
            if ("0".equals(asString)) {
                return 0;
            }
            if ("1".equals(asString)) {
                return 1;
            }
            return null;
        }
    }
}
