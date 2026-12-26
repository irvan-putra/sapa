package com.vanipy.sapa;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/** The pose post-processing, which is pure Java and decides who is in frame and who is waving. */
public class PoseMathTest {

    private static float[][] blank() { return new float[56][8400]; }

    private static void anchor(float[][] o, int i, float cx, float cy, float w, float h, float conf) {
        o[0][i] = cx; o[1][i] = cy; o[2][i] = w; o[3][i] = h; o[4][i] = conf;
    }

    @Test public void decodeKeepsWhatClearsConfidenceAndScalesToTheFrame() {
        float[][] o = blank();
        anchor(o, 0, 320, 320, 100, 200, 0.9f);
        anchor(o, 1, 10, 10, 10, 10, 0.1f);
        List<PoseMath.Det> dets = PoseMath.decode(o, 320, 320);
        assertEquals(1, dets.size());
        PoseMath.Det d = dets.get(0);
        // the decoder normalises: a 640-space centre over a 320-wide frame lands at 1.0
        assertEquals(1.0f, d.cx, 1e-4f);
        assertEquals(0.3125f, d.w, 1e-4f);
        assertEquals(1.0f, d.cy, 1e-4f);
        assertEquals(0.625f, d.h, 1e-4f);
    }

    @Test public void decodeDropsTheWeakerOfTwoBoxesOnTheSamePerson() {
        float[][] o = blank();
        anchor(o, 0, 320, 320, 100, 100, 0.9f);
        anchor(o, 1, 322, 322, 100, 100, 0.8f);
        anchor(o, 2, 60, 60, 40, 40, 0.7f);
        List<PoseMath.Det> dets = PoseMath.decode(o, 640, 640);
        assertEquals(2, dets.size());
        assertEquals(0.9f, dets.get(0).conf, 1e-6f);
    }

    @Test public void iouIsOneForTheSameBoxAndZeroWhenApart() {
        PoseMath.Det a = new PoseMath.Det(); a.cx = 100; a.cy = 100; a.w = 50; a.h = 50;
        PoseMath.Det b = new PoseMath.Det(); b.cx = 100; b.cy = 100; b.w = 50; b.h = 50;
        PoseMath.Det c = new PoseMath.Det(); c.cx = 500; c.cy = 500; c.w = 50; c.h = 50;
        assertEquals(1f, PoseMath.iou(a, b), 1e-4f);
        assertEquals(0f, PoseMath.iou(a, c), 1e-6f);
    }

    @Test public void aNoseMakesTheHeadPositionAndAWristAboveItIsARaisedHand() {
        PoseMath.Det d = new PoseMath.Det();
        d.cx = 0.5f; d.cy = 0.5f; d.w = 0.2f; d.h = 0.4f; d.conf = 0.9f;
        d.kp[0] = 0.5f; d.kp[1] = 0.3f; d.kp[2] = 0.9f;
        d.kp[9 * 3] = 0.6f; d.kp[9 * 3 + 1] = 0.1f; d.kp[9 * 3 + 2] = 0.9f;
        Person p = PoseMath.toPerson(d, 0f, 0f, 1f, 1f);
        assertEquals(0.5f, p.nx, 1e-4f);
        assertEquals(0.3f, p.ny, 1e-4f);
        assertTrue("the wrist is above the nose", p.raised);
    }

    @Test public void withoutANoseTheBoxTopStandsInForTheHead() {
        PoseMath.Det d = new PoseMath.Det();
        d.cx = 0.5f; d.cy = 0.5f; d.w = 0.2f; d.h = 0.4f; d.conf = 0.9f;
        Person p = PoseMath.toPerson(d, 0f, 0f, 1f, 1f);
        assertEquals(0.5f, p.nx, 1e-4f);
        assertEquals(0.3f, p.ny, 1e-4f);
        assertFalse("no wrist was seen", p.raised);
    }

    @Test public void seenFromBehindAWristAboveBothShouldersStillCounts() {
        PoseMath.Det d = new PoseMath.Det();
        d.cx = 0.5f; d.cy = 0.5f; d.w = 0.2f; d.h = 0.4f; d.conf = 0.9f;
        d.kp[5 * 3 + 1] = 0.3f; d.kp[5 * 3 + 2] = 0.9f;
        d.kp[6 * 3 + 1] = 0.32f; d.kp[6 * 3 + 2] = 0.9f;
        d.kp[10 * 3] = 0.7f; d.kp[10 * 3 + 1] = 0.1f; d.kp[10 * 3 + 2] = 0.9f;
        assertTrue("the wrist is above both shoulders", PoseMath.toPerson(d, 0f, 0f, 1f, 1f).raised);
    }

    @Test public void aWeakWristDoesNotCount() {
        PoseMath.Det d = new PoseMath.Det();
        d.cx = 0.5f; d.cy = 0.5f; d.w = 0.2f; d.h = 0.4f; d.conf = 0.9f;
        d.kp[0] = 0.5f; d.kp[1] = 0.3f; d.kp[2] = 0.9f;
        d.kp[9 * 3] = 0.6f; d.kp[9 * 3 + 1] = 0.1f; d.kp[9 * 3 + 2] = 0.1f;
        assertFalse(PoseMath.toPerson(d, 0f, 0f, 1f, 1f).raised);
    }

    @Test public void theSamePersonInTwoTilesIsMergedAndARaisedHandSurvives() {
        Person a = new Person(); a.x0 = 0.1f; a.y0 = 0.1f; a.x1 = 0.3f; a.y1 = 0.5f; a.nx = 0.2f; a.ny = 0.15f;
        Person b = new Person(); b.x0 = 0.11f; b.y0 = 0.11f; b.x1 = 0.31f; b.y1 = 0.51f; b.nx = 0.21f; b.ny = 0.16f; b.raised = true;
        List<Person> all = new ArrayList<>();
        PoseMath.merge(all, Arrays.asList(a));
        PoseMath.merge(all, Arrays.asList(b));
        assertEquals(1, all.size());
        assertTrue("the waving hand from the second tile is kept", all.get(0).raised);
    }

    @Test public void aHeadInTheSamePlaceIsTheSamePersonEvenWithoutBoxOverlap() {
        Person a = new Person(); a.x0 = 0f; a.y0 = 0f; a.x1 = 0.1f; a.y1 = 0.1f; a.nx = 0.5f; a.ny = 0.5f;
        Person b = new Person(); b.x0 = 0.8f; b.y0 = 0.8f; b.x1 = 0.9f; b.y1 = 0.9f; b.nx = 0.505f; b.ny = 0.505f;
        List<Person> all = new ArrayList<>();
        PoseMath.merge(all, Arrays.asList(a, b));
        assertEquals(1, all.size());
    }

    @Test public void boxIouIsZeroWhenThereIsNoUnion() {
        Person a = new Person(); a.x0 = 0.5f; a.y0 = 0.5f; a.x1 = 0.5f; a.y1 = 0.5f;
        Person b = new Person(); b.x0 = 0.5f; b.y0 = 0.5f; b.x1 = 0.5f; b.y1 = 0.5f;
        assertEquals(0f, PoseMath.boxIou(a, b), 1e-6f);
    }

    @Test public void visibleKeypointsAreCounted() {
        PoseMath.Det d = new PoseMath.Det();
        d.kp[0 * 3 + 2] = 0.9f;
        d.kp[5 * 3 + 2] = 0.6f;
        d.kp[6 * 3 + 2] = 0.4f;
        assertEquals(2, PoseMath.visKp(d));
    }

    @Test public void aWeakScoreIsNotAPerson() {
        PoseMath.Det d = new PoseMath.Det();
        d.conf = 0.1f; d.w = 0.2f; d.h = 0.2f;
        assertFalse(PoseMath.accept(d, true));
        assertFalse(PoseMath.accept(d, false));
    }

    @Test public void tooFewBodyPointsIsNotAPerson() {
        PoseMath.Det d = new PoseMath.Det();
        d.conf = 0.9f; d.w = 0.2f; d.h = 0.2f;
        for (int k = 0; k < 4; k++) d.kp[k * 3 + 2] = 0.9f;
        assertFalse(PoseMath.accept(d, true));
    }

    @Test public void aShoulderPlusAHeadOrAHipIsAPerson() {
        PoseMath.Det d = new PoseMath.Det();
        d.conf = 0.9f; d.w = 0.2f; d.h = 0.2f;
        d.kp[0 * 3 + 2] = 0.9f; d.kp[1 * 3 + 2] = 0.9f; d.kp[5 * 3 + 2] = 0.9f;
        d.kp[6 * 3 + 2] = 0.9f; d.kp[7 * 3 + 2] = 0.9f; d.kp[8 * 3 + 2] = 0.9f;
        assertTrue(PoseMath.accept(d, true));

        PoseMath.Det hipOnly = new PoseMath.Det();
        hipOnly.conf = 0.9f; hipOnly.w = 0.2f; hipOnly.h = 0.2f;
        hipOnly.kp[5 * 3 + 2] = 0.9f;
        for (int k = 11; k < 17; k++) hipOnly.kp[k * 3 + 2] = 0.9f;
        assertTrue("a shoulder and hips are enough", PoseMath.accept(hipOnly, true));
    }

    @Test public void noShoulderIsNotAPerson() {
        PoseMath.Det d = new PoseMath.Det();
        d.conf = 0.9f; d.w = 0.2f; d.h = 0.2f;
        for (int k = 0; k < 5; k++) d.kp[k * 3 + 2] = 0.9f;
        d.kp[11 * 3 + 2] = 0.9f; d.kp[12 * 3 + 2] = 0.9f;
        assertFalse(PoseMath.accept(d, true));
    }

    @Test public void aTileSizedBoxIsNotOnePersonAndATinyBoxIsNothing() {
        PoseMath.Det big = new PoseMath.Det();
        big.conf = 0.9f; big.w = 0.95f; big.h = 0.95f;
        big.kp[0 * 3 + 2] = 0.9f; big.kp[5 * 3 + 2] = 0.9f;
        big.kp[6 * 3 + 2] = 0.9f; big.kp[1 * 3 + 2] = 0.9f; big.kp[2 * 3 + 2] = 0.9f;
        assertTrue("the same box is fine in a full frame", PoseMath.accept(big, true));
        assertFalse("but not in a tile", PoseMath.accept(big, false));

        PoseMath.Det tiny = new PoseMath.Det();
        tiny.conf = 0.9f; tiny.w = 0.01f; tiny.h = 0.01f;
        tiny.kp[0 * 3 + 2] = 0.9f; tiny.kp[5 * 3 + 2] = 0.9f;
        tiny.kp[6 * 3 + 2] = 0.9f; tiny.kp[1 * 3 + 2] = 0.9f; tiny.kp[2 * 3 + 2] = 0.9f;
        assertFalse(PoseMath.accept(tiny, true));
    }

    @Test public void aPersonMustBeSeenInAPreviousFrameToCount() {
        Person c = new Person(); c.x0 = 0.1f; c.y0 = 0.1f; c.x1 = 0.3f; c.y1 = 0.5f;
        Person same = new Person(); same.x0 = 0.11f; same.y0 = 0.11f; same.x1 = 0.31f; same.y1 = 0.51f;
        Person elsewhere = new Person(); elsewhere.x0 = 0.7f; elsewhere.y0 = 0.7f; elsewhere.x1 = 0.9f; elsewhere.y1 = 0.9f;
        List<List<Person>> prev = new ArrayList<>();
        prev.add(Arrays.asList(same));
        List<Person> kept = PoseMath.confirm(Arrays.asList(c, elsewhere), prev);
        assertEquals(1, kept.size());
        assertSame(c, kept.get(0));

        List<List<Person>> empty = new ArrayList<>();
        assertTrue(PoseMath.confirm(Arrays.asList(c), empty).isEmpty());
    }

    private static PoseMath.Det body(float cx, float cy, float w, float h, float conf) {
        PoseMath.Det d = new PoseMath.Det();
        d.cx = cx; d.cy = cy; d.w = w; d.h = h; d.conf = conf;
        return d;
    }

    private static void kp(PoseMath.Det d, int index, float x, float y, float conf) {
        d.kp[index * 3] = x; d.kp[index * 3 + 1] = y; d.kp[index * 3 + 2] = conf;
    }

    private static void wholeBody(PoseMath.Det d) {
        for (int k : new int[]{0, 1, 2, 3, 4, 5, 6, 11, 12, 13, 14}) kp(d, k, d.cx, d.cy, 0.9f);
    }

    @Test public void aWristBelowTheNoseIsNotARaisedHand() {
        PoseMath.Det d = body(0.5f, 0.5f, 0.2f, 0.4f, 0.9f);
        kp(d, 0, 0.5f, 0.3f, 0.9f);
        kp(d, 9, 0.6f, 0.7f, 0.9f);
        kp(d, 10, 0.4f, 0.7f, 0.9f);
        assertFalse("a hand at the waist is not raised", PoseMath.toPerson(d, 0f, 0f, 1f, 1f).raised);
    }

    @Test public void seenFromBehindAHandAboveBothShouldersIsRaised() {
        PoseMath.Det d = body(0.5f, 0.5f, 0.2f, 0.4f, 0.9f);
        kp(d, 5, 0.45f, 0.35f, 0.9f);
        kp(d, 6, 0.55f, 0.35f, 0.9f);
        kp(d, 9, 0.5f, 0.1f, 0.9f);
        assertTrue("with no face, the shoulders are the line", PoseMath.toPerson(d, 0f, 0f, 1f, 1f).raised);
    }

    @Test public void seenFromBehindWithOneShoulderMissingTheHandIsNotCounted() {
        PoseMath.Det d = body(0.5f, 0.5f, 0.2f, 0.4f, 0.9f);
        kp(d, 5, 0.45f, 0.35f, 0.9f);
        kp(d, 9, 0.5f, 0.1f, 0.9f);
        assertFalse("one shoulder is not enough to say a hand is up", PoseMath.toPerson(d, 0f, 0f, 1f, 1f).raised);
    }

    @Test public void aBodyWithoutAShoulderIsNotAPerson() {
        PoseMath.Det d = body(0.5f, 0.5f, 0.2f, 0.4f, 0.9f);
        for (int k : new int[]{0, 1, 2, 3, 4, 11, 12, 13, 14}) kp(d, k, d.cx, d.cy, 0.9f);
        assertFalse("no shoulder, no person", PoseMath.accept(d, true));
    }

    @Test public void aBodyWithAHeadAndNoHipsIsStillAPerson() {
        PoseMath.Det d = body(0.5f, 0.5f, 0.2f, 0.4f, 0.9f);
        for (int k : new int[]{0, 1, 2, 3, 4, 5, 6}) kp(d, k, d.cx, d.cy, 0.9f);
        assertTrue("a head is enough evidence with a shoulder", PoseMath.accept(d, true));
    }

    @Test public void aBoxAsBigAsTheTileIsNotOnePerson() {
        PoseMath.Det d = body(0.5f, 0.5f, 0.95f, 0.95f, 0.9f);
        wholeBody(d);
        assertFalse("a box that fills the tile is not one person", PoseMath.accept(d, false));
        assertTrue("the same box in the full frame is not judged that way", PoseMath.accept(d, true));
    }

    @Test public void aBoxTooSmallToBeAPersonIsDropped() {
        PoseMath.Det d = body(0.5f, 0.5f, 0.03f, 0.03f, 0.9f);
        wholeBody(d);
        assertFalse("a speck is not a person", PoseMath.accept(d, true));
    }

    @Test public void onlyTheRightShoulderIsEnoughToSeeAShoulder() {
        PoseMath.Det d = body(0.5f, 0.5f, 0.2f, 0.4f, 0.9f);
        for (int k : new int[]{0, 1, 2, 3, 4, 6, 11, 12, 13, 14}) kp(d, k, d.cx, d.cy, 0.9f);
        assertTrue("either shoulder will do", PoseMath.accept(d, true));
    }

    @Test public void onlyTheRightHipIsEnoughToSeeAHip() {
        PoseMath.Det d = body(0.5f, 0.5f, 0.2f, 0.4f, 0.9f);
        for (int k : new int[]{0, 1, 2, 3, 4, 5, 6, 12, 13, 14}) kp(d, k, d.cx, d.cy, 0.9f);
        assertTrue("either hip will do", PoseMath.accept(d, true));
    }

    @Test public void aShoulderWithNoHeadAndNoHipsIsNotAPerson() {
        PoseMath.Det d = body(0.5f, 0.5f, 0.2f, 0.4f, 0.9f);
        for (int k : new int[]{5, 6, 7, 8, 9, 10, 13, 14}) kp(d, k, d.cx, d.cy, 0.9f);
        // eight points, so the count passes; there is no head and no hip, so the rule is what refuses it
        assertFalse("a shoulder alone is not a body", PoseMath.accept(d, true));
    }

    @Test public void aWideShortBoxInATileIsNotRefusedForItsSize() {
        PoseMath.Det d = body(0.5f, 0.5f, 0.95f, 0.5f, 0.9f);
        wholeBody(d);
        assertTrue("only a box that fills the tile both ways is refused", PoseMath.accept(d, false));
    }

    @Test public void seenFromBehindWithTheRightShoulderMissingTheHandIsNotCounted() {
        PoseMath.Det d = body(0.5f, 0.5f, 0.2f, 0.4f, 0.9f);
        kp(d, 6, 0.55f, 0.35f, 0.9f);
        kp(d, 9, 0.5f, 0.1f, 0.9f);
        assertFalse("one shoulder, the other one, is still one", PoseMath.toPerson(d, 0f, 0f, 1f, 1f).raised);
    }

    @Test public void seenFromBehindAHandBelowTheShouldersIsNotRaised() {
        PoseMath.Det d = body(0.5f, 0.5f, 0.2f, 0.4f, 0.9f);
        kp(d, 5, 0.45f, 0.35f, 0.9f);
        kp(d, 6, 0.55f, 0.35f, 0.9f);
        kp(d, 9, 0.5f, 0.6f, 0.9f);
        assertFalse("a hand at the side is not up", PoseMath.toPerson(d, 0f, 0f, 1f, 1f).raised);
    }
}
