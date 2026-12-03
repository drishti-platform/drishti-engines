/*
 * Drishti Engines · first-party engines by contract.
 *
 * Copyright (c) 2026 Ashutosh Sinha <ajsinha@gmail.com>.
 * All rights reserved.
 *
 * PROPRIETARY AND CONFIDENTIAL.
 *
 * This file is the confidential and proprietary property of Ashutosh Sinha.
 * Unauthorised copying, use, modification, distribution or disclosure of this
 * file, via any medium, is strictly prohibited except with the express prior
 * written permission of the copyright holder.
 *
 * See the LICENSE file in the root of this repository for the full terms.
 */
package com.ash.engines.python;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The Arrow IPC stream format written without a library: the four column types the hand-over carries (64-bit integers, doubles, booleans,
 * text; nullable), as one schema message, record-batch messages and the end of stream. It is the Java twin of the worker's own pure-Python
 * writer ({@code engine_python/arrow.py}), so the engine JAR holds no Arrow, netty or JSON library (a JAR a host loads has only the platform
 * libraries to lean on, and its scan reads every class in it).
 */
final class ArrowIpc {

    /** The column types of the hand-over. */
    enum Kind { INT64, FLOAT64, BOOL, UTF8 }

    /** One column's name and type, the schema. */
    record Field(String name, Kind kind) {}

    /** One column of one batch: the values by type (the others null), and the null rows (null when none). */
    record Values(long[] ints, double[] doubles, boolean[] flags, String[] texts, boolean[] nulls) {}

    // Arrow's flatbuffer enums (Schema.fbs, Message.fbs)
    private static final int T_INT = 2, T_FLOAT = 3, T_UTF8 = 5, T_BOOL = 6;
    private static final int H_SCHEMA = 1, H_BATCH = 3;
    private static final int P_DOUBLE = 2;
    private static final int V5 = 4;

    private ArrowIpc() {
    }

    /** Writes the schema message. */
    static void schema(OutputStream out, List<Field> fields) throws IOException {
        Fb fb = new Fb();
        List<Integer> offsets = new ArrayList<>();
        for (Field f : fields) {
            int typeOff;
            int type;
            switch (f.kind()) {
                case INT64 -> {
                    fb.start(2);
                    fb.addScalar(0, 4, 64);
                    fb.addScalar(1, 1, 1);
                    type = T_INT;
                    typeOff = fb.end();
                }
                case FLOAT64 -> {
                    fb.start(1);
                    fb.addScalar(0, 2, P_DOUBLE);
                    type = T_FLOAT;
                    typeOff = fb.end();
                }
                case BOOL -> {
                    fb.start(0);
                    type = T_BOOL;
                    typeOff = fb.end();
                }
                default -> {
                    fb.start(0);
                    type = T_UTF8;
                    typeOff = fb.end();
                }
            }
            offsets.add(field(fb, f.name(), type, typeOff));
        }
        int fv = fb.offsetsVector(offsets);
        fb.start(4);
        fb.addScalar(0, 2, 0);
        fb.addOffset(1, fv);
        encap(out, message(fb, H_SCHEMA, fb.end(), 0), List.of());
    }

    /** Writes one record batch of {@code rows} rows. */
    static void batch(OutputStream out, List<Field> fields, List<Values> columns, int rows) throws IOException {
        List<long[]> nodes = new ArrayList<>();
        List<byte[]> bufs = new ArrayList<>();
        for (int c = 0; c < fields.size(); c++) {
            Values v = columns.get(c);
            int nulls = 0;
            byte[] validity = new byte[0];
            if (v.nulls() != null) {
                for (int i = 0; i < rows; i++) {
                    if (v.nulls()[i]) {
                        nulls++;
                    }
                }
            }
            if (nulls > 0) {
                validity = new byte[(rows + 7) / 8];
                for (int i = 0; i < rows; i++) {
                    if (!v.nulls()[i]) {
                        validity[i >> 3] |= (byte) (1 << (i & 7));
                    }
                }
            }
            nodes.add(new long[] {rows, nulls});
            bufs.add(validity);
            switch (fields.get(c).kind()) {
                case INT64 -> {
                    ByteBuffer b = ByteBuffer.allocate(rows * 8).order(ByteOrder.LITTLE_ENDIAN);
                    for (int i = 0; i < rows; i++) {
                        b.putLong(v.ints()[i]);
                    }
                    bufs.add(b.array());
                }
                case FLOAT64 -> {
                    ByteBuffer b = ByteBuffer.allocate(rows * 8).order(ByteOrder.LITTLE_ENDIAN);
                    for (int i = 0; i < rows; i++) {
                        b.putDouble(v.doubles()[i]);
                    }
                    bufs.add(b.array());
                }
                case BOOL -> {
                    byte[] bits = new byte[(rows + 7) / 8];
                    for (int i = 0; i < rows; i++) {
                        if (v.flags()[i]) {
                            bits[i >> 3] |= (byte) (1 << (i & 7));
                        }
                    }
                    bufs.add(bits);
                }
                default -> {
                    ByteBuffer offs = ByteBuffer.allocate((rows + 1) * 4).order(ByteOrder.LITTLE_ENDIAN);
                    java.io.ByteArrayOutputStream data = new java.io.ByteArrayOutputStream();
                    offs.putInt(0);
                    for (int i = 0; i < rows; i++) {
                        String s = v.texts()[i];
                        if (s != null && (v.nulls() == null || !v.nulls()[i])) {
                            data.writeBytes(s.getBytes(StandardCharsets.UTF_8));
                        }
                        offs.putInt(data.size());
                    }
                    bufs.add(offs.array());
                    bufs.add(data.toByteArray());
                }
            }
        }
        List<long[]> spans = new ArrayList<>();
        long at = 0;
        for (byte[] b : bufs) {
            spans.add(new long[] {at, b.length});
            at += b.length + pad8(b.length);
        }
        Fb fb = new Fb();
        int bv = fb.structVector(spans);
        int nv = fb.structVector(nodes);
        fb.start(5);
        fb.addScalar(0, 8, rows);
        fb.addOffset(1, nv);
        fb.addOffset(2, bv);
        encap(out, message(fb, H_BATCH, fb.end(), at), bufs);
    }

    /** Writes the end of the stream. */
    static void end(OutputStream out) throws IOException {
        out.write(new byte[] {-1, -1, -1, -1, 0, 0, 0, 0});
    }

    private static int pad8(int n) {
        return (8 - n % 8) % 8;
    }

    private static int field(Fb fb, String name, int type, int typeOff) {
        int n = fb.string(name);
        int ch = fb.offsetsVector(List.of());
        fb.start(7);
        fb.addOffset(0, n);
        fb.addScalar(1, 1, 1);
        fb.addScalar(2, 1, type);
        fb.addOffset(3, typeOff);
        fb.addOffset(5, ch);
        return fb.end();
    }

    private static byte[] message(Fb fb, int headerType, int header, long bodyLength) {
        fb.start(5);
        fb.addScalar(0, 2, V5);
        fb.addScalar(1, 1, headerType);
        fb.addOffset(2, header);
        fb.addScalar(3, 8, bodyLength);
        return fb.finish(fb.end());
    }

    private static void encap(OutputStream out, byte[] meta, List<byte[]> body) throws IOException {
        int padded = meta.length + ((8 - (meta.length + 8) % 8) % 8);
        ByteBuffer head = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        head.putInt(-1).putInt(padded);
        out.write(head.array());
        out.write(meta);
        out.write(new byte[padded - meta.length]);
        for (byte[] b : body) {
            out.write(b);
            out.write(new byte[pad8(b.length)]);
        }
    }

    /** A minimal flatbuffer builder (the official algorithm: the buffer is filled from its end towards its start). */
    private static final class Fb {
        private byte[] buf = new byte[1024];
        private int head = buf.length;
        private int minalign = 1;
        private int[] vtable;
        private int objectEnd;

        int offset() {
            return buf.length - head;
        }

        private void grow(int need) {
            while (head < need) {
                int old = buf.length;
                byte[] next = new byte[old * 2];
                System.arraycopy(buf, 0, next, old, old);
                buf = next;
                head += old;
            }
        }

        private void pad(int n) {
            head -= n;
            java.util.Arrays.fill(buf, head, head + n, (byte) 0);
        }

        void prep(int size, int additional) {
            minalign = Math.max(minalign, size);
            int align = (~(buf.length - head + additional) + 1) & (size - 1);
            grow(align + size + additional);
            pad(align);
        }

        /** Places a little-endian value of {@code n} bytes just before the head. */
        private void place(int n, long v) {
            head -= n;
            for (int i = 0; i < n; i++) {
                buf[head + i] = (byte) (v >> (8 * i));
            }
        }

        int scalar(int n, long v) {
            prep(n, 0);
            place(n, v);
            return offset();
        }

        void uoffset(int off) {
            prep(4, 0);
            place(4, offset() - off + 4);
        }

        int string(String s) {
            byte[] b = s.getBytes(StandardCharsets.UTF_8);
            prep(4, b.length + 1);
            place(1, 0);
            head -= b.length;
            System.arraycopy(b, 0, buf, head, b.length);
            place(4, b.length);
            return offset();
        }

        int offsetsVector(List<Integer> offs) {
            prep(4, 4 * offs.size());
            for (int i = offs.size() - 1; i >= 0; i--) {
                uoffset(offs.get(i));
            }
            place(4, offs.size());
            return offset();
        }

        /** A vector of 16-byte structs of two int64 (FieldNode, Buffer). */
        int structVector(List<long[]> pairs) {
            prep(4, 16 * pairs.size());
            prep(8, 16 * pairs.size());
            for (int i = pairs.size() - 1; i >= 0; i--) {
                prep(8, 16);
                place(8, pairs.get(i)[1]);
                place(8, pairs.get(i)[0]);
            }
            place(4, pairs.size());
            return offset();
        }

        void start(int slots) {
            vtable = new int[slots];
            objectEnd = offset();
        }

        void addScalar(int slot, int n, long v) {
            vtable[slot] = scalar(n, v);
        }

        void addOffset(int slot, int off) {
            uoffset(off);
            vtable[slot] = offset();
        }

        int end() {
            scalar(4, 0);
            int obj = offset();
            for (int i = vtable.length - 1; i >= 0; i--) {
                scalar(2, vtable[i] != 0 ? obj - vtable[i] : 0);
            }
            scalar(2, obj - objectEnd);
            scalar(2, (vtable.length + 2) * 2);
            int vt = offset();
            int at = buf.length - obj;
            int v = vt - obj;
            for (int i = 0; i < 4; i++) {
                buf[at + i] = (byte) (v >> (8 * i));
            }
            vtable = null;
            return obj;
        }

        byte[] finish(int root) {
            prep(minalign, 4);
            uoffset(root);
            return java.util.Arrays.copyOfRange(buf, head, buf.length);
        }
    }
}
