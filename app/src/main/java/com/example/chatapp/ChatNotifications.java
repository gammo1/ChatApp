package com.example.chatapp;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.text.TextUtils;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.messaging.FirebaseMessaging;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class ChatNotifications {
    static final String CONVERSATION_ID = "conversation_id";
    private static final String CHANNEL = "chat_messages";

    private ChatNotifications() { }

    static boolean enabled(Context context) {
        return context.getSharedPreferences("ChatAppProfile", Context.MODE_PRIVATE)
                .getBoolean("notifications_enabled", true);
    }

    static boolean permitted(Context context) {
        return Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    private static String installationId(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("ChatAppNotifications", Context.MODE_PRIVATE);
        String id = prefs.getString("installation_id", null);
        if (id == null) {
            id = UUID.randomUUID().toString();
            prefs.edit().putString("installation_id", id).apply();
        }
        return id;
    }

    static void register(Context context) {
        Context app = context.getApplicationContext();
        if (!SessionManager.isLoggedIn(app)) return;
        String username = SessionManager.getUsernameLower(app);
        FirebaseMessaging.getInstance().getToken().addOnSuccessListener(token -> {
            if (SessionManager.isLoggedIn(app) && username.equals(SessionManager.getUsernameLower(app))) {
                saveToken(app, username, token);
            }
        });
    }

    static void saveToken(Context context, String username, String token) {
        if (TextUtils.isEmpty(username) || TextUtils.isEmpty(token)) return;
        Map<String, Object> data = new HashMap<>();
        data.put("token", token);
        data.put("enabled", enabled(context));
        data.put("updatedAt", FieldValue.serverTimestamp());
        FirebaseFirestore.getInstance().collection("profiles").document(username)
                .collection("devices").document(installationId(context)).set(data);
    }

    static void unregister(Context context) {
        if (!SessionManager.isLoggedIn(context)) return;
        FirebaseFirestore.getInstance().collection("profiles").document(SessionManager.getUsernameLower(context))
                .collection("devices").document(installationId(context)).delete();
    }

    static void show(Context context, String title, String body, String conversationId, String messageId) {
        if (!enabled(context) || !permitted(context) || TextUtils.isEmpty(conversationId)) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Chat messages",
                    NotificationManager.IMPORTANCE_HIGH));
        }
        Intent intent = new Intent(context, MainActivity.class)
                .putExtra(CONVERSATION_ID, conversationId)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int id = messageId != null ? messageId.hashCode() : conversationId.hashCode();
        PendingIntent pending = PendingIntent.getActivity(context, id, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder notification = new NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_email)
                .setContentTitle(TextUtils.isEmpty(title) ? "New message" : title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pending);
        NotificationManagerCompat.from(context).notify(id, notification.build());
    }
}
