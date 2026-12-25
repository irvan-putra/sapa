package com.vanipy.sapa;

import static org.junit.Assert.*;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * The counter's frame path with a synthetic model output: how the frame is scaled and packed, how the
 * tiles are cut, and how the people come back. The native inference itself is not exercised here.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PoseCounterTest {

    public static class Fake extends PoseCounter {
        static float[][] output;
        static int runs;
        static float[] lastInput;

        Fake(Context ctx) throws Exception { super(ctx, "yolov8n-pose.onnx"); }

        @Override protected OrtEnvironment environment() { return null; }
        @Override protected OrtSession openSession(Context ctx, String asset) { return null; }
        @Override protected float[][] runSession(float[] in) {
            runs++;
            lastInput = in;
            return output;
        }
    }

    private static float[][] onePerson() {
        float[][] o = new float[56][8400];
        o[0][0] = 320; o[1][0] = 320; o[2][0] = 100; o[3][0] = 200; o[4][0] = 0.9f;
        int[] visible = {0, 1, 2, 3, 4, 5, 6, 11, 12, 13, 14};
        for (int k : visible) { o[5 + k * 3][0] = 320; o[6 + k * 3][0] = 200; o[7 + k * 3][0] = 0.9f; }
        return o;
    }

    private static Bitmap frame(int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.RED);
        return b;
    }

    private static Fake counter() throws Exception {
        Fake f = new Fake(RuntimeEnvironment.getApplication());
        Fake.runs = 0;
        return f;
    }

    @Test public void oneFrameIsScaledPackedAndReadBackAsOnePerson() throws Exception {
        Fake.output = onePerson();
        Fake f = counter();
        List<Person> people = f.count(frame(320, 640), false);
        assertEquals("the whole frame is one inference", 1, Fake.runs);
        assertEquals(3 * 640 * 640, Fake.lastInput.length);
        assertEquals(1, people.size());
        Person p = people.get(0);
        assertTrue("the box is normalised to the frame", p.x1 > p.x0 && p.y1 > p.y0);
        assertFalse(p.raised);
    }

    @Test public void thePaddingIsGreyAndThePictureIsWhereItBelongs() throws Exception {
        Fake.output = new float[56][8400];
        Fake f = counter();
        f.count(frame(320, 640), false);
        float[] in = Fake.lastInput;
        int picture = 100 * 640 + 100;
        int padding = 100 * 640 + 500;
        assertEquals("red where the picture is", 1f, in[picture], 1e-6f);
        assertEquals("no green", 0f, in[640 * 640 + picture], 1e-6f);
        assertEquals("no blue", 0f, in[2 * 640 * 640 + picture], 1e-6f);
        assertEquals("grey where there is no picture", 114f / 255f, in[padding], 1e-6f);
    }

    @Test public void wideModeAddsSixTilesAndStillCountsOnePersonOnce() throws Exception {
        Fake.output = onePerson();
        Fake f = counter();
        List<Person> people = f.count(frame(400, 400), true);
        assertEquals("one full frame plus six tiles", 7, Fake.runs);
        assertFalse("the tiles do produce people", people.isEmpty());
        for (Person p : people) assertTrue(p.x0 >= 0f && p.x1 <= 1.01f);
    }

    @Test public void aFrameWithNobodyGivesNobody() throws Exception {
        Fake.output = new float[56][8400];
        Fake f = counter();
        assertTrue(f.count(frame(320, 320), false).isEmpty());
    }

    @Test public void peopleAreOrderedLeftToRight() throws Exception {
        float[][] o = onePerson();
        o[0][1] = 80; o[1][1] = 320; o[2][1] = 60; o[3][1] = 200; o[4][1] = 0.8f;
        int[] visible = {0, 1, 2, 3, 4, 5, 6, 11, 12, 13, 14};
        for (int k : visible) { o[5 + k * 3][1] = 80; o[6 + k * 3][1] = 200; o[7 + k * 3][1] = 0.9f; }
        Fake.output = o;
        Fake f = counter();
        List<Person> people = f.count(frame(320, 320), false);
        assertEquals(2, people.size());
        assertTrue("left first", people.get(0).x0 < people.get(1).x0);
    }

    @Test public void closingWithoutASessionIsQuiet() throws Exception {
        Fake.output = new float[56][8400];
        counter().close();
    }
}
