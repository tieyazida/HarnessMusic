package com.tieyazida.claudemusic.api;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * 酷我官方接口使用的 DES 变体（对应 LenoMusic 的 kuwo_des.leno）。
 *
 * <p>与标准 DES 的两点差异：
 * <ul>
 *   <li>密钥按小端（little-endian）解释，位序整体镜像；</li>
 *   <li>E / PC2 两张表中的 -1 位恰好落在每个字节高 2 位，因此中间值每个字节都 ≤ 0x3F，
 *       sbox 可以直接用字节值当下标。</li>
 * </ul>
 *
 * <p>加密公式：{@code encryptQuery(q) = base64(crypt(utf8(q), "ylzsxkwm", mode=0))}。
 * 金标向量：{@code "A" -> "lRB6F4cFq24="}、{@code "ABCDEFG" -> "c728gu5BkTk="}。
 */
public final class KuwoDes {

    private static final long MASK32 = 0xFFFFFFFFL;
    private static final long MASK64 = 0xFFFFFFFFFFFFFFFFL;
    private static final String SECRET_KEY_SONG = "ylzsxkwm";

    private static final int[] ROTLS = {1, 1, 2, 2, 2, 2, 2, 2, 1, 2, 2, 2, 2, 2, 2, 1};
    private static final long[] ROTMASK = {0L, 0x100001L, 0x300003L};

    private static final int[] E = {
            31, 0, 1, 2, 3, 4, -1, -1, 3, 4, 5, 6, 7, 8, -1, -1,
            7, 8, 9, 10, 11, 12, -1, -1, 11, 12, 13, 14, 15, 16, -1, -1,
            15, 16, 17, 18, 19, 20, -1, -1, 19, 20, 21, 22, 23, 24, -1, -1,
            23, 24, 25, 26, 27, 28, -1, -1, 27, 28, 29, 30, 31, 30, -1, -1
    };

    private static final int[] IP1 = {
            39, 7, 47, 15, 55, 23, 63, 31, 38, 6, 46, 14, 54, 22, 62, 30,
            37, 5, 45, 13, 53, 21, 61, 29, 36, 4, 44, 12, 52, 20, 60, 28,
            35, 3, 43, 11, 51, 19, 59, 27, 34, 2, 42, 10, 50, 18, 58, 26,
            33, 1, 41, 9, 49, 17, 57, 25, 32, 0, 40, 8, 48, 16, 56, 24
    };

    private static final int[] IP2 = {
            57, 49, 41, 33, 25, 17, 9, 1, 59, 51, 43, 35, 27, 19, 11, 3,
            61, 53, 45, 37, 29, 21, 13, 5, 63, 55, 47, 39, 31, 23, 15, 7,
            56, 48, 40, 32, 24, 16, 8, 0, 58, 50, 42, 34, 26, 18, 10, 2,
            60, 52, 44, 36, 28, 20, 12, 4, 62, 54, 46, 38, 30, 22, 14, 6
    };

    private static final int[] PBOX = {
            15, 6, 19, 20, 28, 11, 27, 16, 0, 14, 22, 25, 4, 17, 30, 9,
            1, 7, 23, 13, 31, 26, 2, 8, 18, 12, 29, 5, 21, 10, 3, 24
    };

    private static final int[] PC1 = {
            56, 48, 40, 32, 24, 16, 8, 0, 57, 49, 41, 33, 25, 17, 9, 1,
            58, 50, 42, 34, 26, 18, 10, 2, 59, 51, 43, 35, 62, 54, 46, 38,
            30, 22, 14, 6, 61, 53, 45, 37, 29, 21, 13, 5, 60, 52, 44, 36,
            28, 20, 12, 4, 27, 19, 11, 3
    };

    private static final int[] PC2 = {
            13, 16, 10, 23, 0, 4, -1, -1, 2, 27, 14, 5, 20, 9, -1, -1,
            22, 18, 11, 3, 25, 7, -1, -1, 15, 6, 26, 19, 12, 1, -1, -1,
            40, 51, 30, 36, 46, 54, -1, -1, 29, 39, 50, 44, 32, 47, -1, -1,
            43, 48, 38, 55, 33, 52, -1, -1, 45, 41, 49, 35, 28, 31, -1, -1
    };

    private static final int[][] SBOX = {
            {14, 4, 3, 15, 2, 13, 5, 3, 13, 14, 6, 9, 11, 2, 0, 5, 4, 1, 10, 12, 15, 6, 9, 10, 1, 8, 12, 7, 8, 11, 7, 0,
                    0, 15, 10, 5, 14, 4, 9, 10, 7, 8, 12, 3, 13, 1, 3, 6, 15, 12, 6, 11, 2, 9, 5, 0, 4, 2, 11, 14, 1, 7, 8, 13},
            {15, 0, 9, 5, 6, 10, 12, 9, 8, 7, 2, 12, 3, 13, 5, 2, 1, 14, 7, 8, 11, 4, 0, 3, 14, 11, 13, 6, 4, 1, 10, 15,
                    3, 13, 12, 11, 15, 3, 6, 0, 4, 10, 1, 7, 8, 4, 11, 14, 13, 8, 0, 6, 2, 15, 9, 5, 7, 1, 10, 12, 14, 2, 5, 9},
            {10, 13, 1, 11, 6, 8, 11, 5, 9, 4, 12, 2, 15, 3, 2, 14, 0, 6, 13, 1, 3, 15, 4, 10, 14, 9, 7, 12, 5, 0, 8, 7,
                    13, 1, 2, 4, 3, 6, 12, 11, 0, 13, 5, 14, 6, 8, 15, 2, 7, 10, 8, 15, 4, 9, 11, 5, 9, 0, 14, 3, 10, 7, 1, 12},
            {7, 10, 1, 15, 0, 12, 11, 5, 14, 9, 8, 3, 9, 7, 4, 8, 13, 6, 2, 1, 6, 11, 12, 2, 3, 0, 5, 14, 10, 13, 15, 4,
                    13, 3, 4, 9, 6, 10, 1, 12, 11, 0, 2, 5, 0, 13, 14, 2, 8, 15, 7, 4, 15, 1, 10, 7, 5, 6, 12, 11, 3, 8, 9, 14},
            {2, 4, 8, 15, 7, 10, 13, 6, 4, 1, 3, 12, 11, 7, 14, 0, 12, 2, 5, 9, 10, 13, 0, 3, 1, 11, 15, 5, 6, 8, 9, 14,
                    14, 11, 5, 6, 4, 1, 3, 10, 2, 12, 15, 0, 13, 2, 8, 5, 11, 8, 0, 15, 7, 14, 9, 4, 12, 7, 10, 9, 1, 13, 6, 3},
            {12, 9, 0, 7, 9, 2, 14, 1, 10, 15, 3, 4, 6, 12, 5, 11, 1, 14, 13, 0, 2, 8, 7, 13, 15, 5, 4, 10, 8, 3, 11, 6,
                    10, 4, 6, 11, 7, 9, 0, 6, 4, 2, 13, 1, 9, 15, 3, 8, 15, 3, 1, 14, 12, 5, 11, 0, 2, 12, 14, 7, 5, 10, 8, 13},
            {4, 1, 3, 10, 15, 12, 5, 0, 2, 11, 9, 6, 8, 7, 6, 9, 11, 4, 12, 15, 0, 3, 10, 5, 14, 13, 7, 8, 13, 14, 1, 2,
                    13, 6, 14, 9, 4, 1, 2, 14, 11, 13, 5, 0, 1, 10, 8, 3, 0, 11, 3, 5, 9, 4, 15, 2, 7, 8, 12, 15, 10, 7, 6, 12},
            {13, 7, 10, 0, 6, 9, 5, 15, 8, 4, 3, 10, 11, 14, 12, 5, 2, 11, 9, 6, 15, 12, 0, 3, 4, 1, 14, 13, 1, 2, 7, 8,
                    1, 2, 12, 15, 10, 4, 0, 3, 13, 14, 6, 9, 7, 8, 9, 6, 15, 1, 5, 12, 3, 10, 14, 5, 8, 7, 11, 0, 4, 13, 2, 11}
    };

    private KuwoDes() {
    }

    private static long shuffle(int[] table, int bits, long value) {
        long out = 0L;
        for (int p = 0; p < bits; p++) {
            int src = table[p];
            if (src >= 0 && ((value >>> src) & 1L) != 0L) {
                out |= (1L << p);
            }
        }
        return out;
    }

    private static long[] makeSubKeys(long keyInt, int mode) {
        long[] keys = new long[16];
        long cv = shuffle(PC1, 56, keyInt);
        for (int i = 0; i < 16; i++) {
            int amount = ROTLS[i];
            long mask = ROTMASK[amount];
            cv = (((cv & mask) << (28 - amount)) | ((cv & (MASK64 - mask)) >>> amount)) & MASK64;
            keys[i] = shuffle(PC2, 64, cv);
        }
        if (mode == 1) {
            long[] reversed = new long[16];
            for (int i = 0; i < 16; i++) {
                reversed[i] = keys[15 - i];
            }
            return reversed;
        }
        return keys;
    }

    private static long des64(long[] keys, long block) {
        long permuted = shuffle(IP2, 64, block);
        long left = permuted & MASK32;
        long right = (permuted >>> 32) & MASK32;
        for (int i = 0; i < 16; i++) {
            long mixed = shuffle(E, 64, right) ^ keys[i];
            long bits = 0L;
            for (int b = 7; b >= 0; b--) {
                int idx = (int) ((mixed >>> (b * 8)) & 0xFFL);
                bits = (bits << 4) | (SBOX[b][idx] & 0xFL);
            }
            long newLeft = right;
            long newRight = (left ^ shuffle(PBOX, 32, bits)) & MASK32;
            left = newLeft;
            right = newRight;
        }
        long pre = ((left & MASK32) << 32) | (right & MASK32);
        return shuffle(IP1, 64, pre);
    }

    private static long keyFromString(String key) {
        byte[] bs = key.getBytes(StandardCharsets.UTF_8);
        long value = 0L;
        for (int i = 0; i < 8 && i < bs.length; i++) {
            value |= ((long) (bs[i] & 0xFF)) << (i * 8);
        }
        return value & MASK64;
    }

    private static byte[] crypt(byte[] msg, int mode) {
        long[] keys = makeSubKeys(keyFromString(SECRET_KEY_SONG), mode);
        int total = msg.length;
        int fullBlocks = total / 8;
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(total + 8);
        for (int m = 0; m < fullBlocks; m++) {
            long block = 0L;
            for (int i = 0; i < 8; i++) {
                block |= ((long) (msg[m * 8 + i] & 0xFF)) << (i * 8);
            }
            appendBlock(out, des64(keys, block));
        }
        if (total % 8 != 0 || mode == 0) {
            long tail = 0L;
            for (int i = 0; i < total % 8; i++) {
                tail |= ((long) (msg[fullBlocks * 8 + i] & 0xFF)) << (i * 8);
            }
            appendBlock(out, des64(keys, tail));
        }
        return out.toByteArray();
    }

    private static void appendBlock(java.io.ByteArrayOutputStream out, long value) {
        for (int k = 0; k < 8; k++) {
            out.write((int) ((value >>> (k * 8)) & 0xFFL));
        }
    }

    /** 酷我官方 mobi.s 接口要求的 q 参数。 */
    public static String encryptQuery(String query) {
        if (query == null) {
            query = "";
        }
        byte[] encrypted = crypt(query.getBytes(StandardCharsets.UTF_8), 0);
        return Base64.getEncoder().encodeToString(encrypted);
    }
}
