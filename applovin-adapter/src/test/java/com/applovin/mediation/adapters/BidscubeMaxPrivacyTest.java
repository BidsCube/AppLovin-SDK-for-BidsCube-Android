package com.applovin.mediation.adapters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.os.Bundle;

import com.applovin.mediation.adapter.parameters.MaxAdapterParameters;
import com.bidscube.sdk.config.SDKConfig;

import org.junit.Test;

public class BidscubeMaxPrivacyTest {

    @Test
    public void mergeIntoBuilderHonorsMaxSignals() {
        MaxAdapterParameters params = mock(MaxAdapterParameters.class);
        when(params.hasUserConsent()).thenReturn(true);
        when(params.isDoNotSell()).thenReturn(false);
        when(params.isAgeRestrictedUser()).thenReturn(false);
        when(params.isTesting()).thenReturn(false);
        when(params.getServerParameters()).thenReturn(new Bundle());

        SDKConfig.Builder builder = new SDKConfig.Builder(null);
        BidscubeMaxPrivacy.mergeIntoBuilder(builder, null, params);
        SDKConfig cfg = builder.build();
        assertEquals(Boolean.TRUE, cfg.getHasUserConsent());
        assertEquals(Boolean.FALSE, cfg.getDoNotSell());
        assertFalse(cfg.isEnableLogging());
    }

    @Test
    public void testingEnablesLogging() {
        MaxAdapterParameters params = mock(MaxAdapterParameters.class);
        when(params.isTesting()).thenReturn(true);
        when(params.getServerParameters()).thenReturn(new Bundle());
        SDKConfig.Builder builder = new SDKConfig.Builder(null);
        BidscubeMaxPrivacy.mergeIntoBuilder(builder, null, params);
        assertTrue(builder.build().isEnableLogging());
    }

    @Test
    public void secondMergeWithNullConsentClearsGrant() {
        MaxAdapterParameters grantedParams = mock(MaxAdapterParameters.class);
        when(grantedParams.hasUserConsent()).thenReturn(true);
        when(grantedParams.isTesting()).thenReturn(false);
        when(grantedParams.getServerParameters()).thenReturn(new Bundle());
        SDKConfig.Builder builder = new SDKConfig.Builder(null);
        BidscubeMaxPrivacy.mergeIntoBuilder(builder, null, grantedParams);
        SDKConfig granted = builder.build();

        MaxAdapterParameters revokedParams = mock(MaxAdapterParameters.class);
        when(revokedParams.hasUserConsent()).thenReturn(null);
        when(revokedParams.isTesting()).thenReturn(false);
        when(revokedParams.getServerParameters()).thenReturn(new Bundle());
        SDKConfig.Builder again = granted.toBuilder();
        BidscubeMaxPrivacy.mergeIntoBuilder(again, granted, revokedParams);
        assertNull(again.build().getHasUserConsent());
    }
}