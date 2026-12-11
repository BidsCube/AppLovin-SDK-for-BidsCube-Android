package com.bidscube.sdk.privacy;

import java.util.HashMap;
import java.util.Map;

final class MapCmpStore implements CmpPreferenceStore {

    final Map<String, Object> values = new HashMap<>();

    void put(String key, Object value) {
        values.put(key, value);
    }

    void remove(String key) {
        values.remove(key);
    }

    @Override
    public boolean contains(String key) {
        return values.containsKey(key);
    }

    @Override
    public String getString(String key) {
        Object value = values.get(key);
        return value instanceof String ? (String) value : null;
    }

    @Override
    public Integer getZeroOrOne(String key) {
        Object value = values.get(key);
        if (value instanceof Integer) {
            int number = (Integer) value;
            return (number == 0 || number == 1) ? number : null;
        }
        if (value instanceof String) {
            if ("0".equals(value)) {
                return 0;
            }
            if ("1".equals(value)) {
                return 1;
            }
        }
        return null;
    }
}
