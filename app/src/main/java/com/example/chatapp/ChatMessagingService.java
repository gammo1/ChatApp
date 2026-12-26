package com.example.chatapp;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

public class ChatMessagingService extends FirebaseMessagingService {
    @Override
    public void onNewToken(String token) {
        if (SessionManager.isLoggedIn(this)) {
            ChatNotifications.saveToken(this, SessionManager.getUsernameLower(this), token);
        }
    }

    @Override
    public void onMessageReceived(RemoteMessage message) {
        Map<String, String> data = message.getData();
        if (!SessionManager.isLoggedIn(this)
                || !SessionManager.getUsernameLower(this).equals(data.get("recipient"))) return;
        ChatNotifications.show(this, data.get("title"), data.get("body"),
                data.get(ChatNotifications.CONVERSATION_ID), data.get("message_id"));
    }
}
