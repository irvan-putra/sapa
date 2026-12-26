package com.vanipy.sapa;

/**
 * What PoseCounter needs from a model, and nothing more: a packed tensor in, the raw YOLOv8-pose
 * output out.
 *
 * An interface rather than overridable methods on the counter, so that exactly one class talks to
 * ONNX Runtime and everything else is ordinary Java. A JVM test passes a fake model and drives the
 * whole frame path; the real one is measured where the native library can load, on a device.
 */
interface PoseModel extends AutoCloseable {
    float[][] run(float[] input) throws Exception;

    void close() throws Exception;
}
