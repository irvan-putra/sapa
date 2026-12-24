package com.vanipy.sapa;

import static org.junit.Assert.*;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** What the overlay actually paints: a highlight, a raised hand, and a plain person, each in its own color. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class OverlayViewTest {

    private static Person person(float x0, float y0, float x1, float y1, boolean raised, float conf) {
        Person p = new Person();
        p.x0 = x0; p.y0 = y0; p.x1 = x1; p.y1 = y1; p.raised = raised; p.conf = conf;
        return p;
    }

    private static Bitmap render(OverlayView v, int w, int h) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        v.layout(0, 0, w, h);
        v.draw(new Canvas(bmp));
        return bmp;
    }

    private static int count(Bitmap bmp, int color) {
        int n = 0;
        for (int x = 0; x < bmp.getWidth(); x++) {
            for (int y = 0; y < bmp.getHeight(); y++) if (bmp.getPixel(x, y) == color) n++;
        }
        return n;
    }

    @Test public void nobodyInFramePaintsNothing() {
        OverlayView v = new OverlayView(RuntimeEnvironment.getApplication());
        v.set(new ArrayList<>(), 640, 480, -1);
        Bitmap bmp = render(v, 200, 200);
        assertEquals(0, count(bmp, 0xFF73A89A));
        assertEquals(0, count(bmp, 0xFFFFD400));
    }

    @Test public void eachStateHasItsOwnColor() {
        OverlayView v = new OverlayView(RuntimeEnvironment.getApplication());
        List<Person> people = new ArrayList<>();
        people.add(person(0.05f, 0.05f, 0.25f, 0.45f, false, 0.91f));
        people.add(person(0.35f, 0.05f, 0.55f, 0.45f, true, 0.80f));
        people.add(person(0.65f, 0.05f, 0.85f, 0.45f, false, 0.70f));
        v.set(people, 640, 480, 2);
        Bitmap bmp = render(v, 200, 200);
        assertTrue("the plain box is drawn", count(bmp, 0xFF73A89A) > 0);
        assertTrue("the raised hand has its own color", count(bmp, 0xFFED313E) > 0);
        assertTrue("the highlighted box has its own color", count(bmp, 0xFFFFD400) > 0);
    }

    @Test public void theHighlightIsThickerThanTheOthers() {
        OverlayView plain = new OverlayView(RuntimeEnvironment.getApplication());
        List<Person> one = new ArrayList<>();
        one.add(person(0.2f, 0.2f, 0.6f, 0.6f, false, 0.5f));
        plain.set(one, 100, 100, -1);
        int thin = count(render(plain, 200, 200), 0xFF73A89A);

        OverlayView hl = new OverlayView(RuntimeEnvironment.getApplication());
        hl.set(one, 100, 100, 0);
        int thick = count(render(hl, 200, 200), 0xFFFFD400);
        assertTrue("a thicker stroke paints more pixels: " + thin + " vs " + thick, thick > thin);
    }
}
