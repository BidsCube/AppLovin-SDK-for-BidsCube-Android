package com.bidscube.sdk.privacy;

/**
 * Minimal CMP preference view. Missing keys, wrong types, and empty strings stay distinguishable.
 */
public interface CmpPreferenceStore {

    boolean contains(String key);

    /**
     * @return the string value, or null when the key is missing or not a string
     */
    String getString(String key);

    /**
     * @return 0 or 1 when the stored value is an int or a decimal string of those values; otherwise null
     */
    Integer getZeroOrOne(String key);
}
