package com.bidscube.sdk.network;

import com.bidscube.sdk.utils.AdImpressionPlan;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TrackerPingerHttpTest {

    @Test
    public void firstAdStart_hitsOnlyThatTracker_and204IsAccepted() throws Exception {
        List<String> requests = new CopyOnWriteArrayList<>();
        ServerSocket server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        Thread acceptor = new Thread(() -> {
            while (!server.isClosed()) {
                try {
                    Socket client = server.accept();
                    InputStream input = client.getInputStream();
                    ByteArrayOutputStream raw = new ByteArrayOutputStream();
                    byte[] buffer = new byte[1024];
                    int read = input.read(buffer);
                    if (read > 0) {
                        raw.write(buffer, 0, read);
                    }
                    String text = new String(raw.toByteArray(), StandardCharsets.US_ASCII);
                    int lineEnd = text.indexOf("\r\n");
                    requests.add(lineEnd > 0 ? text.substring(0, lineEnd) : text);
                    OutputStream output = client.getOutputStream();
                    output.write("HTTP/1.1 204 No Content\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                    output.flush();
                    client.close();
                } catch (Exception ignored) {
                    break;
                }
            }
        });
        acceptor.setDaemon(true);
        acceptor.start();
        try {
            int port = server.getLocalPort();
            String vast = ""
                    + "<VAST version=\"3.0\">"
                    + "<Ad id=\"first\"><InLine><Impression><![CDATA[http://127.0.0.1:" + port
                    + "/first?cb=[CACHEBUSTING]]]></Impression>"
                    + "<Creatives><Creative><Linear><MediaFiles><MediaFile>http://cdn.example/a.mp4</MediaFile></MediaFiles></Linear></Creative></Creatives>"
                    + "</InLine></Ad>"
                    + "<Ad id=\"second\"><InLine><Impression>http://127.0.0.1:" + port + "/second</Impression></InLine></Ad>"
                    + "</VAST>";
            AdImpressionPlan plan = AdImpressionPlan.parse(vast);
            List<String> started = plan.onAdStarted("first");
            assertEquals(1, TrackerPinger.pingUrls("ima.vast.impression", started));

            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (requests.isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            if (requests.isEmpty()) {
                fail("tracking request was not delivered");
            }
            String requestLine = requests.get(0);
            assertTrue(requestLine.contains(" /first?cb="));
            assertFalse(requestLine.contains("CACHEBUSTING"));
            assertTrue(plan.slots().get(0).impressionUrls.get(0).contains("[CACHEBUSTING]"));
            Thread.sleep(200);
            for (String line : requests) {
                if (line.contains(" /second")) {
                    fail("second ad tracker was called: " + line);
                }
            }
        } finally {
            server.close();
        }
    }

    @Test
    public void tracking204_isNotNoFill() {
        assertTrue(TrackerPinger.isTrackingAccepted(204));
        assertTrue(TrackerPinger.isTrackingAccepted(200));
        assertFalse(TrackerPinger.isTrackingAccepted(404));
    }
}
