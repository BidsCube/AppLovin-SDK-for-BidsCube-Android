package com.bidscube.sdk.httpProvider;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.RestrictTo;
import androidx.annotation.VisibleForTesting;

import com.bidscube.sdk.errors.AdErrorCode;
import com.bidscube.sdk.errors.BidscubeRequestException;
import com.bidscube.sdk.network.BidscubeCallback;
import com.bidscube.sdk.network.BidscubeResponse;
import com.bidscube.sdk.network.BidscubeResponseParser;
import com.bidscube.sdk.privacy.IfaQueryGuard;
import com.bidscube.sdk.privacy.PrivacyState;
import com.bidscube.sdk.utils.LogRedactor;
import com.bidscube.sdk.utils.SDKLogger;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.function.Supplier;

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class HttpProvider {

    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();

    static int connectTimeoutMs = 10_000;
    static int readTimeoutMs = 10_000;

    private static volatile Supplier<PrivacyState> privacyStateSupplier;

    @VisibleForTesting
    static volatile Runnable beforeOpenConnectionForTests;

    @VisibleForTesting
    static volatile Function<String, String> outboundUrlTransformerForTests;

    public static void setPrivacyStateSupplier(Supplier<PrivacyState> supplier) {
        privacyStateSupplier = supplier;
    }

    @VisibleForTesting
    public static void setBeforeOpenConnectionForTests(Runnable hook) {
        beforeOpenConnectionForTests = hook;
    }

    @VisibleForTesting
    public static void setOutboundUrlTransformerForTests(Function<String, String> transformer) {
        outboundUrlTransformerForTests = transformer;
    }

    public static void sendGetRequest(String urlString, BidscubeCallback callback) {
        EXECUTOR.execute(() -> {
            HttpURLConnection connection = null;
            try {
                Runnable beforeOpen = beforeOpenConnectionForTests;
                if (beforeOpen != null) {
                    beforeOpen.run();
                }
                String outboundUrl = prepareOutboundUrl(urlString);
                Function<String, String> transform = outboundUrlTransformerForTests;
                if (transform != null) {
                    outboundUrl = transform.apply(outboundUrl);
                }
                logFormattedUrl("Sending GET request to:", outboundUrl);
                URL url = new URL(outboundUrl);
                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(connectTimeoutMs);
                connection.setReadTimeout(readTimeoutMs);

                int responseCode = connection.getResponseCode();
                SDKLogger.d("HttpProvider", "Response code: " + responseCode);

                if (responseCode == HttpURLConnection.HTTP_NO_CONTENT) {
                    SDKLogger.w("HttpProvider", "No ad fill (HTTP 204) host=" + url.getHost());
                    deliver(() -> callback.onFail(new BidscubeRequestException(
                            AdErrorCode.NO_FILL,
                            204,
                            "No ad fill: ad server returned HTTP 204 (No Content)")));
                    return;
                }

                if (responseCode != HttpURLConnection.HTTP_OK) {
                    String responseBody = readErrorBody(connection);
                    deliver(() -> callback.onFail(new BidscubeRequestException(
                            AdErrorCode.HTTP_ERROR,
                            responseCode,
                            "HTTP error: " + responseCode
                                    + (responseBody.isEmpty() ? "" : " — " + truncate(responseBody, 200)))));
                    return;
                }

                java.io.InputStream is = connection.getInputStream();
                java.util.Scanner s = new java.util.Scanner(is).useDelimiter("\\A");
                String responseBody = s.hasNext() ? s.next() : "";
                is.close();
                SDKLogger.d("HttpProvider", "Response body length: " + responseBody.length());

                BidscubeResponse response = BidscubeResponseParser.parse(responseBody);
                if (response != null) {
                    SDKLogger.d("HttpProvider", "Successfully parsed response");
                    deliver(() -> callback.onSuccess(responseCode, response));
                } else {
                    SDKLogger.e("HttpProvider", "Failed to parse response body");
                    deliver(() -> callback.onFail(new BidscubeRequestException(
                            AdErrorCode.INVALID_RESPONSE,
                            "Failed to parse ad server response")));
                }
            } catch (Exception e) {
                SDKLogger.e("HttpProvider", "Request failed: " + e.getMessage(), e);
                deliver(() -> callback.onFail(e instanceof BidscubeRequestException
                        ? e
                        : new BidscubeRequestException(AdErrorCode.NETWORK_ERROR, e.getMessage())));
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        });
    }

    public static String prepareOutboundUrl(String urlString) {
        Supplier<PrivacyState> supplier = privacyStateSupplier;
        if (supplier == null || urlString == null) {
            return urlString;
        }
        PrivacyState state;
        try {
            state = supplier.get();
        } catch (RuntimeException ignored) {
            state = null;
        }
        return IfaQueryGuard.apply(urlString, state);
    }

    private static void deliver(Runnable callback) {
        try {
            Looper main = Looper.getMainLooper();
            if (main != null && Looper.myLooper() != main) {
                new Handler(main).post(callback);
                return;
            }
        } catch (Throwable ignored) {
        }
        callback.run();
    }

    static String formatUrlForLog(String prefix, String urlString) {
        return LogRedactor.formatUrl(prefix, urlString);
    }

    private static void logFormattedUrl(String prefix, String urlString) {
        SDKLogger.v("HttpProvider", formatUrlForLog(prefix, urlString));
    }

    private static String readErrorBody(HttpURLConnection connection) {
        try {
            java.io.InputStream is = connection.getErrorStream();
            if (is == null) {
                return "";
            }
            java.util.Scanner s = new java.util.Scanner(is).useDelimiter("\\A");
            String body = s.hasNext() ? s.next() : "";
            is.close();
            return body;
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String truncate(String s, int max) {
        if (s == null || s.length() <= max) {
            return s != null ? s : "";
        }
        return s.substring(0, max);
    }
}