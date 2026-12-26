package com.vanipy.sapa;

import static org.junit.Assert.*;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The optional Jev photo question: sizes, the request it builds, the answers it reads, and every way it fails. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class JevImageTest {

    @Test public void aPhotoInsideTheLimitsIsSentAsItIs() {
        int[] s = JevImage.targetSize(800, 600);
        assertArrayEquals(new int[]{800, 600}, s);
    }

    @Test public void aHugePhotoIsScaledDownToTheLongestSide() {
        int[] s = JevImage.targetSize(3136, 1568);
        assertEquals(1568, s[0]);
        assertEquals(784, s[1]);
    }

    @Test public void aTinyPhotoIsScaledUpToTheShortestSide() {
        int[] s = JevImage.targetSize(140, 100);
        assertEquals(280, s[1]);
        assertTrue(s[0] >= 280);
    }

    @Test public void aShapeThatCannotFitBothLimitsIsRefused() {
        assertNull(JevImage.targetSize(4000, 100));
        assertNull(JevImage.targetSize(100, 4000));
        assertNull(JevImage.targetSize(0, 100));
        assertNull(JevImage.targetSize(100, -1));
    }

    @Test public void everyShapeThatFitsIsKeptInsideBothLimits() {
        for (int[] shape : new int[][]{{800, 600}, {1568, 280}, {280, 1568}, {3000, 3000}, {140, 100}}) {
            int[] s = JevImage.targetSize(shape[0], shape[1]);
            assertNotNull("this shape fits: " + shape[0] + "x" + shape[1], s);
            assertTrue("the longest side stays inside the limit", Math.max(s[0], s[1]) <= JevImage.MAX_SIDE);
            assertTrue("the shortest side stays at or above it", Math.min(s[0], s[1]) >= JevImage.MIN_SIDE);
        }
    }

    @Test public void theRequestNamesBothQuestionsAndEveryCount() throws Exception {
        JSONObject body = JevImage.buildRequest(new byte[]{1, 2, 3});
        assertEquals("jev-latest", body.getString("model"));
        assertTrue(body.getJSONObject("assets").has(body.getJSONObject("state").getString("photo")));
        JSONObject qs = body.getJSONObject("questions");
        JSONObject people = qs.getJSONObject("people_count");
        JSONObject hands = qs.getJSONObject("raised_hand_count");
        assertTrue(people.getString("instructions").contains("separate people"));
        assertTrue(hands.getString("instructions").contains("Count people, not hands"));
        JSONObject crit = people.getJSONObject("criteria");
        assertEquals("Exactly 1", crit.getString("n1"));
        assertEquals("Exactly 0", crit.getString("n0"));
        assertEquals("More than 30", crit.getString("n31_plus"));
        assertTrue(crit.getString("unclear").contains("Too dark"));
    }

    @Test public void anAnswerIsReadWithItsProbabilities() throws Exception {
        String json = "{\"answers\":{\"people_count\":{\"choice\":\"n3\",\"probabilities\":{\"n3\":0.8}},"
                + "\"raised_hand_count\":{\"choice\":\"n1\",\"probabilities\":{\"n1\":0.55}}}}";
        JevImage.Result r = JevImage.summarize(json);
        assertEquals(3, r.people);
        assertEquals(1, r.hands);
        assertEquals(0.8, r.pPeople, 1e-9);
        assertEquals(0.55, r.pHands, 1e-9);
    }

    @Test public void unclearBecomesMinusOneAndMoreThanMaxBecomesTheCap() throws Exception {
        String json = "{\"answers\":{\"people_count\":{\"choice\":\"unclear\",\"probabilities\":{}},"
                + "\"raised_hand_count\":{\"choice\":\"n31_plus\",\"probabilities\":{}}}}";
        JevImage.Result r = JevImage.summarize(json);
        assertEquals(-1, r.people);
        assertEquals(31, r.hands);
        assertTrue("a missing probability is not a zero", Double.isNaN(r.pPeople));
    }

    @Test public void anAnswerThatMakesNoSenseIsRejected() {
        String json = "{\"answers\":{\"people_count\":{\"choice\":\"nope\",\"probabilities\":{}},"
                + "\"raised_hand_count\":{\"choice\":\"n1\",\"probabilities\":{}}}}";
        try {
            JevImage.summarize(json);
            fail("an unexpected answer must not be read as a count");
        } catch (Exception e) {
            assertTrue(e instanceof IllegalArgumentException);
        }
    }

    @Test public void whatTheScreenShows() {
        assertEquals("?", JevImage.show(-1));
        assertEquals(">30", JevImage.show(31));
        assertEquals("7", JevImage.show(7));
    }

    /** A one-shot local server so the HTTP arms are exercised without leaving the machine. */
    private static final class TinyServer implements AutoCloseable {
        private final ServerSocket socket;

        TinyServer(int status, String body) throws Exception {
            this.socket = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
            Thread thread = new Thread(() -> {
                while (!socket.isClosed()) {
                    try (Socket c = socket.accept()) {
                        BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream()));
                        String line = in.readLine();
                        while (line != null && !line.isEmpty()) line = in.readLine();
                        byte[] payload = body.getBytes("UTF-8");
                        OutputStream o = c.getOutputStream();
                        o.write(("HTTP/1.1 " + status + " X\r\nContent-Length: " + payload.length
                                + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                        o.write(payload);
                        o.flush();
                    } catch (Exception ignored) { return; }
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        String url() { return "http://127.0.0.1:" + socket.getLocalPort() + "/v1/ask"; }

        public void close() { try { socket.close(); } catch (Exception ignored) { } }
    }

    private static void askExpectingFailure(int status, String expected) throws Exception {
        TinyServer s = new TinyServer(status, "{}");
        try {
            JevImage.ask(s.url(), "key", new JSONObject("{\"a\":1}"));
            fail("HTTP " + status + " must be reported");
        } catch (Exception e) {
            assertTrue("message was: " + e.getMessage(), e.getMessage().contains(expected));
        } finally {
            s.close();
        }
    }

    @Test public void aRejectedKeySaysSo() throws Exception {
        askExpectingFailure(401, "rejected the key");
        askExpectingFailure(403, "rejected the key");
    }

    @Test public void aBusyServiceSaysSo() throws Exception {
        askExpectingFailure(429, "busy or rate limited");
        askExpectingFailure(529, "busy or rate limited");
    }

    @Test public void aRefusedPhotoAndATooLargePhotoEachSayTheirOwnThing() throws Exception {
        askExpectingFailure(400, "refused the photo request");
        askExpectingFailure(413, "too large");
        askExpectingFailure(500, "Jev error HTTP 500");
    }

    @Test public void aGoodAnswerComesBackAsCounts() throws Exception {
        String body = "{\"answers\":{\"people_count\":{\"choice\":\"n2\",\"probabilities\":{\"n2\":0.7}},"
                + "\"raised_hand_count\":{\"choice\":\"n0\",\"probabilities\":{\"n0\":0.6}}}}";
        TinyServer s = new TinyServer(200, body);
        try {
            JevImage.Result r = JevImage.ask(s.url(), " key ", new JSONObject("{\"a\":1}"));
            assertEquals(2, r.people);
            assertEquals(0, r.hands);
        } finally {
            s.close();
        }
    }
}
