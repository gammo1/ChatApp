package com.example.chatapp;

import android.graphics.Bitmap;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

final class ConnectQr {
    private static final String PREFIX = "chatapp://connect/";

    private ConnectQr() { }

    static String payload(String accountId) { return PREFIX + accountId; }

    static String accountId(String payload) {
        if (payload == null || !payload.startsWith(PREFIX)) return null;
        String id = payload.substring(PREFIX.length());
        return id.matches("[a-z0-9_]{3,20}") ? id : null;
    }

    static Bitmap image(String accountId) throws WriterException {
        BitMatrix matrix = new QRCodeWriter().encode(payload(accountId), BarcodeFormat.QR_CODE, 768, 768);
        int width = matrix.getWidth(), height = matrix.getHeight();
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                pixels[y * width + x] = matrix.get(x, y) ? 0xFF123D73 : 0xFFFFFFFF;
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
    }
}
