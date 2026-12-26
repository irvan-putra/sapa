package com.vanipy.sapa;

import static org.junit.Assert.*;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The optional second opinion: what it sends, what it reads back, and what it says when it fails. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class JevClientTest {

    private static JevClient.Round round(String q, int hands, int people, boolean manual) {
        JevClient.Round r = new JevClient.Round();
        r.question = q; r.hands = hands; r.people = people; r.manual = manual;
        return r;
    }

    @Test public void theRequestSaysWhereTheNumbersCameFromAndWhatWasAskedBefore() throws Exception {
        JevClient.Round now = round("Who has shipped a feature this week?", 4, 20, false);
        JevClient.Round before = round("", 1, 18, true);
        JSONObject body = JevClient.buildRequest(now, Arrays.asList(before));
        assertEquals("jev-latest", body.getString("model"));
        JSONObject state = body.getJSONObject("state");
        assertEquals(4, state.getInt("hands_raised_at_once"));
        assertEquals(20, state.getInt("people_counted"));
        assertTrue(state.getString("counts_source").startsWith("phone camera estimate"));
        assertEquals("(not entered)", state.getJSONArray("earlier_rounds").getJSONObject(0).getString("question"));
        assertEquals(1, state.getJSONArray("earlier_rounds").getJSONObject(0).getInt("hands"));
        assertTrue(body.getJSONObject("questions").has("audience_reaction"));
        assertTrue(body.getJSONObject("questions").has("follow_up_worth_it"));
        assertEquals("noul", body.getJSONObject("questions").getJSONObject("follow_up_worth_it").getString("type"));
    }

    @Test public void typedNumbersAreSaidToBeTypedAndAnEmptyQuestionIsMarked() throws Exception {
        JSONObject state = JevClient.buildRequest(round("", 0, 0, true), new ArrayList<>()).getJSONObject("state");
        assertEquals("(not entered)", state.getString("moderator_question"));
        assertTrue(state.getString("counts_source").startsWith("typed by the moderator"));
        assertEquals(0, state.getJSONArray("earlier_rounds").length());
    }

    @Test public void theAnswerIsOneReadableLine() throws Exception {
        String json = "{\"answers\":{\"audience_reaction\":{\"choice\":\"mixed\","
                + "\"probabilities\":{\"mixed\":0.62},\"confidence\":0.4},"
                + "\"follow_up_worth_it\":{\"noul\":0.75}}}";
        String line = JevClient.summarize(json);
        assertEquals("Jev: reaction mixed (probability 0.62, confidence 0.40); follow-up worth it 0.75", line);
    }

    @Test public void aMissingProbabilityShowsAsNotANumber() throws Exception {
        String json = "{\"answers\":{\"audience_reaction\":{\"choice\":\"strong\",\"probabilities\":{}},"
                + "\"follow_up_worth_it\":{\"noul\":0.5}}}";
        assertTrue(JevClient.summarize(json).contains("probability NaN"));
    }

    static final class TinyServer implements AutoCloseable {
        private final ServerSocket socket;

        TinyServer(int status, String body) throws Exception {
            this.socket = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
            Thread t = new Thread(() -> {
                while (!socket.isClosed()) {
                    try (Socket c = socket.accept()) {
                        BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream()));
                        String line = in.readLine();
                        while (line != null && !line.isEmpty()) line = in.readLine();
                        byte[] payload = body.getBytes("UTF-8");
                        OutputStream o = c.getOutputStream();
                        o.write(("HTTP/1.1 " + status + " X\r\nContent-Length: " + payload.length
                                + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                        o.write(payload); o.flush();
                    } catch (Exception ignored) { return; }
                }
            });
            t.setDaemon(true);
            t.start();
        }

        String url() { return "http://127.0.0.1:" + socket.getLocalPort() + "/v1/systemone"; }

        public void close() { try { socket.close(); } catch (Exception ignored) { } }
    }

    private static void failsWith(int status, String expected) throws Exception {
        TinyServer s = new TinyServer(status, "{}");
        try {
            JevClient.ask(s.url(), "k", round("q", 1, 2, false), new ArrayList<>());
            fail("HTTP " + status + " must be reported");
        } catch (Exception e) {
            assertTrue("message was: " + e.getMessage(), e.getMessage().contains(expected));
        } finally {
            s.close();
        }
    }

    @Test public void everyFailureSaysWhatWentWrong() throws Exception {
        failsWith(401, "rejected the key");
        failsWith(403, "rejected the key");
        failsWith(429, "busy or rate limited");
        failsWith(529, "busy or rate limited");
        failsWith(400, "Jev error HTTP 400");
    }

    @Test public void anEarlierRoundWithAQuestionInItIsSentAsItWasAsked() throws Exception {
        JevClient.Round before = round("Who has shipped this week?", 2, 19, false);
        JSONObject state = JevClient.buildRequest(round("And who has not?", 1, 19, false), Arrays.asList(before))
                .getJSONObject("state");
        assertEquals("Who has shipped this week?",
                state.getJSONArray("earlier_rounds").getJSONObject(0).getString("question"));
    }

    @Test public void aGoodAnswerComesBackAsTheLine() throws Exception {
        String body = "{\"answers\":{\"audience_reaction\":{\"choice\":\"strong\","
                + "\"probabilities\":{\"strong\":0.9},\"confidence\":0.8},"
                + "\"follow_up_worth_it\":{\"noul\":0.2}}}";
        TinyServer s = new TinyServer(200, body);
        try {
            String line = JevClient.ask(s.url(), " key ", round("q", 3, 10, false), new ArrayList<>());
            assertTrue(line.contains("reaction strong"));
        } finally {
            s.close();
        }
    }

    /** A server that answers with headers and closes without a body: the refusal has no text to read. */
    private static final class EmptyReply implements AutoCloseable {
        private final ServerSocket socket;

        EmptyReply(int status) throws Exception {
            socket = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
            Thread t = new Thread(() -> {
                while (!socket.isClosed()) {
                    try (Socket c = socket.accept()) {
                        BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream()));
                        String line = in.readLine();
                        while (line != null && !line.isEmpty()) line = in.readLine();
                        OutputStream o = c.getOutputStream();
                        o.write(("HTTP/1.1 " + status + " X\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                        o.flush();
                    } catch (Exception ignored) { return; }
                }
            });
            t.setDaemon(true);
            t.start();
        }

        String url() { return "http://127.0.0.1:" + socket.getLocalPort() + "/v1/systemone"; }

        public void close() { try { socket.close(); } catch (Exception ignored) { } }
    }

    @Test public void aRefusalWithNoBodyIsStillReported() throws Exception {
        EmptyReply s = new EmptyReply(500);
        try {
            JevClient.ask(s.url(), "k", round("q", 1, 2, false), new ArrayList<>());
            fail("a 500 must be reported even when the answer carries nothing");
        } catch (Exception e) {
            assertTrue("message was: " + e.getMessage(), e.getMessage().contains("Jev error HTTP 500."));
        } finally {
            s.close();
        }
    }

    @Test public void aRefusalWithNoBodyIsReportedForAPhotoToo() throws Exception {
        EmptyReply s = new EmptyReply(500);
        try {
            JevImage.ask(s.url(), "k", new JSONObject("{\"a\":1}"));
            fail("a 500 must be reported even when the answer carries nothing");
        } catch (Exception e) {
            assertTrue("message was: " + e.getMessage(), e.getMessage().contains("Jev error HTTP 500."));
        } finally {
            s.close();
        }
    }
}
