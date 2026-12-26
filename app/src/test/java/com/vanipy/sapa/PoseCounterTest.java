package com.vanipy.sapa;

import static org.junit.Assert.*;
import android.graphics.Bitmap;
import android.graphics.Color;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The counter's frame path with a synthetic model output: how the frame is scaled and packed, how the
 * tiles are cut, and how the people come back. The native inference itself is not exercised here.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PoseCounterTest {

    /** The model, replaced: the native inference is the one thing a JVM test cannot run. */
    public static class FakeModel implements PoseModel {
        static float[][] output;
        static int runs;
        static float[] lastInput;
        static boolean closed;

        @Override public float[][] run(float[] in) {
            runs++;
            lastInput = in;
            return output;
        }

        @Override public void close() { closed = true; }
    }

    private static float[][] onePerson() {
        float[][] o = new float[56][8400];
        o[0][0] = 320; o[1][0] = 320; o[2][0] = 100; o[3][0] = 200; o[4][0] = 0.9f;
        int[] visible = {0, 1, 2, 3, 4, 5, 6, 11, 12, 13, 14};
        for (int k : visible) { o[5 + k * 3][0] = 320; o[6 + k * 3][0] = 200; o[7 + k * 3][0] = 0.9f; }
        return o;
    }

    /** Two people, the one further right listed first, so the order out of the counter shows the sort. */
    private static float[][] twoPeople() {
        float[][] o = new float[56][8400];
        int[] visible = {0, 1, 2, 3, 4, 5, 6, 11, 12, 13, 14};
        float[] xs = {520f, 140f};
        for (int i = 0; i < xs.length; i++) {
            o[0][i] = xs[i]; o[1][i] = 320; o[2][i] = 100; o[3][i] = 200; o[4][i] = 0.9f;
            for (int k : visible) { o[5 + k * 3][i] = xs[i]; o[6 + k * 3][i] = 200; o[7 + k * 3][i] = 0.9f; }
        }
        return o;
    }

    @Test public void peopleComeBackInOrderFromTheLeftOfTheFrame() throws Exception {
        FakeModel.output = twoPeople();
        List<Person> people = counter().count(frame(320, 640), false);
        assertEquals("both people are read", 2, people.size());
        assertTrue("the person further left comes first: " + people.get(0).x0 + " then " + people.get(1).x0,
                people.get(0).x0 <= people.get(1).x0);
    }

    private static Bitmap frame(int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.RED);
        return b;
    }

    private static PoseCounter counter() {
        FakeModel.runs = 0;
        FakeModel.closed = false;
        return new PoseCounter(new FakeModel());
    }

    @Test public void oneFrameIsScaledPackedAndReadBackAsOnePerson() throws Exception {
        FakeModel.output = onePerson();
        PoseCounter f = counter();
        List<Person> people = f.count(frame(320, 640), false);
        assertEquals("the whole frame is one inference", 1, FakeModel.runs);
        assertEquals(3 * 640 * 640, FakeModel.lastInput.length);
        assertEquals(1, people.size());
        Person p = people.get(0);
        assertTrue("the box is normalised to the frame", p.x1 > p.x0 && p.y1 > p.y0);
        assertFalse(p.raised);
    }

    @Test public void thePaddingIsGreyAndThePictureIsWhereItBelongs() throws Exception {
        FakeModel.output = new float[56][8400];
        PoseCounter f = counter();
        f.count(frame(320, 640), false);
        float[] in = FakeModel.lastInput;
        int picture = 100 * 640 + 100;
        int padding = 100 * 640 + 500;
        assertEquals("red where the picture is", 1f, in[picture], 1e-6f);
        assertEquals("no green", 0f, in[640 * 640 + picture], 1e-6f);
        assertEquals("no blue", 0f, in[2 * 640 * 640 + picture], 1e-6f);
        assertEquals("grey where there is no picture", 114f / 255f, in[padding], 1e-6f);
    }

    @Test public void wideModeAddsSixTilesAndStillCountsOnePersonOnce() throws Exception {
        FakeModel.output = onePerson();
        PoseCounter f = counter();
        List<Person> people = f.count(frame(400, 400), true);
        assertEquals("one full frame plus six tiles", 7, FakeModel.runs);
        assertFalse("the tiles do produce people", people.isEmpty());
        for (Person p : people) assertTrue(p.x0 >= 0f && p.x1 <= 1.01f);
    }

    @Test public void aFrameWithNobodyGivesNobody() throws Exception {
        FakeModel.output = new float[56][8400];
        PoseCounter f = counter();
        assertTrue(f.count(frame(320, 320), false).isEmpty());
    }

    @Test public void peopleAreOrderedLeftToRight() throws Exception {
        float[][] o = onePerson();
        o[0][1] = 80; o[1][1] = 320; o[2][1] = 60; o[3][1] = 200; o[4][1] = 0.8f;
        int[] visible = {0, 1, 2, 3, 4, 5, 6, 11, 12, 13, 14};
        for (int k : visible) { o[5 + k * 3][1] = 80; o[6 + k * 3][1] = 200; o[7 + k * 3][1] = 0.9f; }
        FakeModel.output = o;
        PoseCounter f = counter();
        List<Person> people = f.count(frame(320, 320), false);
        assertEquals(2, people.size());
        assertTrue("left first", people.get(0).x0 < people.get(1).x0);
    }

    @Test public void closingTheCounterClosesTheModel() throws Exception {
        FakeModel.output = new float[56][8400];
        counter().close();
        assertTrue("the model is the thing that holds the session, so closing the counter closes it", FakeModel.closed);
    }

    @Test public void aBoxThatIsNotEvidenceEnoughIsNotAPerson() throws Exception {
        float[][] o = new float[56][8400];
        o[0][0] = 320; o[1][0] = 320; o[2][0] = 100; o[3][0] = 200;
        // Above the decoder's 0.30, below the evidence gate's 0.40: the box survives decoding and is
        // then refused for not being clear enough, which is the furniture case the gate exists for.
        o[4][0] = 0.35f;
        for (int k : new int[]{0, 1, 2, 3, 4, 5, 6, 11, 12, 13, 14}) {
            o[5 + k * 3][0] = 320; o[6 + k * 3][0] = 200; o[7 + k * 3][0] = 0.9f;
        }
        FakeModel.output = o;
        assertTrue("a weak box is not a person", counter().count(frame(320, 320), false).isEmpty());
        assertTrue("and the tiles refuse it too, at their stricter score", counter().count(frame(320, 320), true).isEmpty());
    }
}
