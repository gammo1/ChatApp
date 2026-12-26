package com.example.chatapp;

import android.content.ContentResolver;
import android.net.Uri;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

final class CloudinaryPhotos {
    private static final String CLOUD_NAME = "m96gi4bk";
    private static final String UPLOAD_PRESET = "chatapp_profile_images";
    private static final int MAX_DOWNLOAD_BYTES = 20 * 1024 * 1024;

    private CloudinaryPhotos() { }

    static JSONObject upload(ContentResolver resolver, Uri uri) throws Exception {
        String boundary = "ChatApp" + UUID.randomUUID();
        URL endpoint = new URL("https://api.cloudinary.com/v1_1/" + CLOUD_NAME + "/image/upload");
        HttpURLConnection connection = (HttpURLConnection) endpoint.openConnection();
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(120000);
        connection.setDoOutput(true);
        connection.setChunkedStreamingMode(16384);
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        String mime = resolver.getType(uri);
        if (mime == null || !mime.startsWith("image/")) mime = "application/octet-stream";
        String extension = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
        String filename = extension == null ? "photo" : "photo." + extension;
        try {
            try (InputStream input = resolver.openInputStream(uri);
                 OutputStream output = connection.getOutputStream()) {
                if (input == null) throw new IOException("Cannot open the selected image.");
                write(output, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"upload_preset\"\r\n\r\n"
                        + UPLOAD_PRESET + "\r\n");
                write(output, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n"
                        + "Content-Type: " + mime + "\r\n\r\n");
                copy(input, output, Integer.MAX_VALUE);
                write(output, "\r\n--" + boundary + "--\r\n");
            }
            int code = connection.getResponseCode();
            InputStream response = code >= 200 && code < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            if (response == null) throw new IOException("Upload failed (" + code + ").");
            JSONObject json;
            try (InputStream input = response; ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                copy(input, bytes, 1024 * 1024);
                json = new JSONObject(bytes.toString("UTF-8"));
            }
            if (code < 200 || code >= 300) {
                JSONObject error = json.optJSONObject("error");
                throw new IOException(error != null ? error.optString("message", "Upload failed.") : "Upload failed.");
            }
            if (json.optString("secure_url").isEmpty()) throw new IOException("No image URL returned.");
            return json;
        } finally {
            connection.disconnect();
        }
    }

    static byte[] download(String url) throws IOException {
        URL address = new URL(url);
        if (!"https".equalsIgnoreCase(address.getProtocol())) throw new IOException("Invalid image URL.");
        HttpURLConnection connection = (HttpURLConnection) address.openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(30000);
        try {
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("Image unavailable.");
            try (InputStream input = connection.getInputStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                copy(input, bytes, MAX_DOWNLOAD_BYTES);
                return bytes.toByteArray();
            }
        } finally {
            connection.disconnect();
        }
    }

    private static void write(OutputStream output, String text) throws IOException {
        output.write(text.getBytes(StandardCharsets.UTF_8));
    }

    private static void copy(InputStream input, OutputStream output, int limit) throws IOException {
        byte[] buffer = new byte[16384];
        long total = 0;
        int count;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > limit) throw new IOException("Image is too large.");
            output.write(buffer, 0, count);
        }
    }
}
