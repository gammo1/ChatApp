package com.example.chatapp;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;


import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.app.AlertDialog;

import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.firestore.WriteBatch;
import com.google.firebase.storage.FirebaseStorage;
import com.google.android.material.switchmaterial.SwitchMaterial;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private static final String PROFILE_PREFS = "ChatAppProfile";
    private static final ExecutorService PHOTO_UPLOADS = Executors.newFixedThreadPool(3);
    private static final ExecutorService PHOTO_DOWNLOADS = Executors.newFixedThreadPool(4);

    private String currentScreen = "chats";
    private String currentUsername;
    private String currentUsernameLower;
    private String currentPhone;

    private FirebaseFirestore firestore;
    private SharedPreferences preferences;
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;
    private boolean hasInternetConnection;
    private boolean isActivityStarted;
    private boolean hasContentView;
    private ProfilePhotoViewer activePhotoViewer;
    private String viewedProfileFrom;
    private final android.util.LruCache<String, Bitmap> viewerCache =
            new android.util.LruCache<String, Bitmap>(24 * 1024 * 1024) {
                @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
            };
    private static final long PRESENCE_TTL_MS = 60000;
    private final Handler presenceHandler = new Handler(Looper.getMainLooper());
    private final Runnable presenceTick = new Runnable() {
        @Override public void run() {
            if (!isActivityStarted) return;
            if (hasInternetConnection) setUserOnline(true);
            for (PresenceBinding binding : activePresenceBindings) binding.render();
            presenceHandler.postDelayed(this, 20000);
        }
    };

    private ListenerRegistration chatsListener;
    private ListenerRegistration contactsListener;
    private ListenerRegistration messagesListener;
    private final List<ListenerRegistration> presenceListeners = new ArrayList<>();
    private final List<PresenceBinding> activePresenceBindings = new ArrayList<>();

    private EditText searchInput;
    private ActivityResultLauncher<String[]> photoPicker;
    private ActivityResultLauncher<String[]> conversationPhotoPicker;
    private ActivityResultLauncher<String[]> groupPhotoPicker;
    private ActivityResultLauncher<Intent> savePhotoPicker;
    private ActivityResultLauncher<com.journeyapps.barcodescanner.ScanOptions> qrScanner;
    private ActivityResultLauncher<String> saveQrPicker;
    private String pendingSavePhotoUrl;
    private byte[] pendingSavePhotoBytes;
    private String photoTargetId;
    private boolean photoTargetGroup;
    private ActivityResultLauncher<String> contactsPermission;
    private ActivityResultLauncher<String> notificationPermission;
    private final List<View> conversationCards = new ArrayList<>();

    private String activeConversationId;
    private String activeConversationTitle;
    private String activeConversationSubtitle;
    private boolean activeConversationIsGroup;
    private String activeConversationOtherUsernameLower;

    private static class ContactEntry {
        final String username;
        final String usernameLower;
        final String displayName;
        final String status;
        final boolean online;
        final String photoBase64;

        ContactEntry(String username, String usernameLower, String displayName, String status,
                     boolean online, String photoBase64) {
            this.username = username;
            this.usernameLower = usernameLower;
            this.displayName = displayName;
            this.status = status;
            this.online = online;
            this.photoBase64 = photoBase64;
        }
    }

    private final class AvatarBadge {
        final FrameLayout root;
        final ImageView image;
        final TextView fallback;
        final View onlineDot;
        String currentPhotoValue;

        AvatarBadge(String label, String photoBase64, boolean online, boolean group, int sizeDp, int dotDp) {
            root = new FrameLayout(MainActivity.this);
            root.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
            image = new ImageView(MainActivity.this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackgroundResource(group ? R.drawable.bg_group_avatar : R.drawable.bg_avatar);
            image.setClipToOutline(true);
            fallback = new TextView(MainActivity.this);
            fallback.setGravity(Gravity.CENTER);
            fallback.setText(initialOf(label));
            fallback.setTextColor(0xFFFFFFFF);
            fallback.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.max(14, sizeDp / 2));
            fallback.setTypeface(null, Typeface.BOLD);
            fallback.setBackgroundResource(group ? R.drawable.bg_group_avatar : R.drawable.bg_avatar);
            root.addView(image, new FrameLayout.LayoutParams(-1, -1));
            root.addView(fallback, new FrameLayout.LayoutParams(-1, -1));
            onlineDot = new View(MainActivity.this);
            onlineDot.setBackgroundResource(R.drawable.bg_online_dot);
            FrameLayout.LayoutParams dotParams = new FrameLayout.LayoutParams(dp(dotDp), dp(dotDp),
                    Gravity.TOP | Gravity.END);
            root.addView(onlineDot, dotParams);
            setPhoto(photoBase64);
            setOnline(online);
        }

        void setPhoto(String encoded) {
            if (TextUtils.isEmpty(encoded)) return;
            if (encoded.equals(currentPhotoValue)) return;
            currentPhotoValue = encoded;
            loadPhotoInto(image, encoded, () -> {
                image.setVisibility(View.VISIBLE);
                fallback.setVisibility(View.GONE);
            });
        }

        void setOnline(boolean online) {
            onlineDot.setVisibility(online ? View.VISIBLE : View.GONE);
        }
    }

    private final class PresenceBinding {
        final AvatarBadge avatar;
        final TextView statusText;
        boolean remoteOnline;
        long lastHeartbeat;

        PresenceBinding(AvatarBadge avatar, TextView statusText, boolean remoteOnline) {
            this.avatar = avatar;
            this.statusText = statusText;
            updatePresence(remoteOnline);
        }

        void updatePresence(boolean online) {
            remoteOnline = online;
            lastHeartbeat = online ? System.currentTimeMillis() : 0;
            render();
        }

        void updatePresence(DocumentSnapshot profile) {
            remoteOnline = Boolean.TRUE.equals(profile.getBoolean("online"));
            lastHeartbeat = presenceTime(profile);
            render();
        }

        void render() {
            boolean connected = hasInternetConnection && isActivityStarted;
            boolean visibleOnline = connected && remoteOnline && isFreshPresence(lastHeartbeat);
            if (avatar != null) avatar.setOnline(visibleOnline);
            if (statusText != null) {
                statusText.setText(visibleOnline ? "Online" : "Last seen recently");
                statusText.setTextColor(visibleOnline ? 0xFF32845A : ContextCompat.getColor(MainActivity.this, R.color.app_muted));
            }
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        boolean darkMode = getSharedPreferences(PROFILE_PREFS, MODE_PRIVATE)
                .getBoolean("dark_mode", false);
        AppCompatDelegate.setDefaultNightMode(darkMode
                ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        if (!SessionManager.isLoggedIn(this)) {
            startActivity(new Intent(this, WelcomeActivity.class));
            finish();
            return;
        }

        firestore = FirebaseFirestore.getInstance();
        preferences = getSharedPreferences(PROFILE_PREFS, MODE_PRIVATE);
        qrScanner = registerForActivityResult(new com.journeyapps.barcodescanner.ScanContract(), result -> {
            if (result.getContents() != null) connectFromQr(result.getContents());
        });
        saveQrPicker = registerForActivityResult(new ActivityResultContracts.CreateDocument("image/png"), uri -> {
            if (uri != null && !TextUtils.isEmpty(currentUsernameLower)) saveConnectQr(uri);
        });
        photoPicker = registerForActivityResult(new ActivityResultContracts.OpenMultipleDocuments(), uris -> {
            if (uris != null && !uris.isEmpty()) {
                for (Uri uri : uris) {
                    try {
                        getContentResolver().takePersistableUriPermission(uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    } catch (SecurityException ignored) { }
                    uploadProfilePhoto(uri);
                }
            }
        });
        conversationPhotoPicker = registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
            if (uri != null && photoTargetId != null) uploadConversationPhoto(uri, photoTargetId, photoTargetGroup);
        });
        groupPhotoPicker = registerForActivityResult(new ActivityResultContracts.OpenMultipleDocuments(), uris -> {
            if (uris != null && photoTargetId != null) {
                String groupId = photoTargetId;
                for (Uri uri : uris) uploadConversationPhoto(uri, groupId, true);
            }
        });
        savePhotoPicker = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            String url = pendingSavePhotoUrl;
            pendingSavePhotoUrl = null;
            if (result.getResultCode() == RESULT_OK && result.getData() != null && url != null) {
                Uri destination = result.getData().getData();
                if (destination != null) writePhotoToDevice(url, destination);
            }
        });
        if (savedInstanceState != null) {
            photoTargetId = savedInstanceState.getString("photo_target_id");
            photoTargetGroup = savedInstanceState.getBoolean("photo_target_group");
            pendingSavePhotoUrl = savedInstanceState.getString("pending_save_photo");
        }
        contactsPermission = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (granted && currentScreen.equals("contacts")) loadSavedPhoneContacts();
        });
        notificationPermission = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (!granted) {
                preferences.edit().putBoolean("notifications_enabled", false).apply();
                if ("settings".equals(currentScreen)) {
                    SwitchMaterial toggle = findViewById(R.id.notificationsSwitch);
                    if (toggle != null) toggle.setChecked(false);
                }
            }
            ChatNotifications.register(this);
        });

        currentUsername = SessionManager.getUsername(this);
        currentUsernameLower = SessionManager.getUsernameLower(this);
        currentPhone = SessionManager.getPhone(this);
        connectivityManager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        registerNetworkCallback();
        refreshInternetConnection();

        setupBackButton();
        showChats();
        if (savedInstanceState != null && "settings".equals(savedInstanceState.getString("screen"))) showSettings();
        ChatNotifications.register(this);
        if (ChatNotifications.enabled(this) && !ChatNotifications.permitted(this)
                && !preferences.getBoolean("notification_permission_asked", false)) {
            requestNotificationPermission();
        }
        openNotificationConversation(getIntent());
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("screen", currentScreen);
        outState.putString("photo_target_id", photoTargetId);
        outState.putBoolean("photo_target_group", photoTargetGroup);
        outState.putString("pending_save_photo", pendingSavePhotoUrl);
    }

    private void pickConversationPhoto(boolean groupPicture) {
        if (TextUtils.isEmpty(activeConversationId)) return;
        photoTargetId = activeConversationId;
        photoTargetGroup = groupPicture;
        if (groupPicture) groupPhotoPicker.launch(new String[]{"image/*"});
        else conversationPhotoPicker.launch(new String[]{"image/*"});
    }

    private void uploadConversationPhoto(Uri uri, String conversationId, boolean groupPicture) {
        android.content.ContentResolver resolver = getApplicationContext().getContentResolver();
        FirebaseFirestore db = firestore;
        String sender = currentUsername;
        String senderLower = currentUsernameLower;
        Toast.makeText(this, "Uploading photo…", Toast.LENGTH_SHORT).show();
        PHOTO_UPLOADS.execute(() -> {
            try {
                String url = CloudinaryPhotos.upload(resolver, uri).getString("secure_url");
                DocumentReference conversation = db.collection("conversations").document(conversationId);
                if (groupPicture) {
                    DocumentReference newPhoto = conversation.collection("photos").document();
                    db.runTransaction(tx -> {
                        DocumentSnapshot group = tx.get(conversation);
                        if (!group.exists()) throw new IllegalStateException("Group unavailable");
                        String previous = group.getString("photoUrl");
                        if (!Boolean.TRUE.equals(group.getBoolean("hasPhotoGallery")) && !TextUtils.isEmpty(previous)) {
                            Map<String, Object> legacy = new HashMap<>();
                            legacy.put("url", previous);
                            legacy.put("createdAt", FieldValue.serverTimestamp());
                            tx.set(conversation.collection("photos").document("legacy"), legacy);
                        }
                        Map<String, Object> photo = new HashMap<>();
                        photo.put("url", url);
                        photo.put("createdAt", FieldValue.serverTimestamp());
                        tx.set(newPhoto, photo);
                        tx.update(conversation, "photoUrl", url, "hasPhotoGallery", true, "updatedAt", FieldValue.serverTimestamp());
                        return null;
                    })
                            .addOnSuccessListener(unused -> {
                                if ("group_management".equals(currentScreen) && conversationId.equals(activeConversationId)) {
                                    ImageView image = findViewById(R.id.groupPhotoImage);
                                    if (image != null) loadPhotoInto(image, url, null);
                                }
                                showPhotoUploadResult("Group photo updated.");
                            })
                            .addOnFailureListener(error -> showPhotoUploadResult("Could not save group photo."));
                } else {
                    DocumentReference message = conversation.collection("messages").document();
                    Map<String, Object> data = new HashMap<>();
                    data.put("senderUsername", sender);
                    data.put("senderUsernameLower", senderLower);
                    data.put("text", "");
                    data.put("type", "image");
                    data.put("photoUrl", url);
                    data.put("createdAt", FieldValue.serverTimestamp());
                    Map<String, Object> preview = new HashMap<>();
                    preview.put("lastMessage", "Photo");
                    preview.put("lastMessageId", message.getId());
                    preview.put("lastMessageSender", sender);
                    preview.put("lastMessageAt", FieldValue.serverTimestamp());
                    preview.put("hiddenLastFor", FieldValue.delete());
                    WriteBatch batch = db.batch();
                    batch.set(message, data);
                    batch.update(conversation, preview);
                    batch.commit().addOnFailureListener(error -> showPhotoUploadResult("Could not send photo."));
                }
            } catch (Exception error) {
                showPhotoUploadResult("Could not upload photo: " + error.getMessage());
            }
        });
    }

    private void requestNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT >= 33 && !ChatNotifications.permitted(this)) {
            preferences.edit().putBoolean("notification_permission_asked", true).apply();
            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (firestore != null) openNotificationConversation(intent);
    }

    @SuppressWarnings("unchecked")
    private void openNotificationConversation(Intent intent) {
        String id = intent.getStringExtra(ChatNotifications.CONVERSATION_ID);
        if (TextUtils.isEmpty(id)) return;
        intent.removeExtra(ChatNotifications.CONVERSATION_ID);
        firestore.collection("conversations").document(id).get().addOnSuccessListener(doc -> {
            if (!doc.exists() || isFinishing() || isDestroyed()) return;
            Object members = doc.get("participants");
            if (!(members instanceof List) || !((List<?>) members).contains(currentUsernameLower)) return;
            activeConversationId = id;
            activeConversationIsGroup = "group".equals(doc.getString("type"));
            activeConversationTitle = doc.getString("title");
            activeConversationOtherUsernameLower = null;
            if (!activeConversationIsGroup) {
                Map<String, Object> names = (Map<String, Object>) doc.get("participantNames");
                for (Object member : (List<?>) members) {
                    if (!currentUsernameLower.equals(member)) {
                        activeConversationOtherUsernameLower = String.valueOf(member);
                        Object name = names != null ? names.get(member) : null;
                        activeConversationTitle = name != null ? String.valueOf(name) : String.valueOf(member);
                        break;
                    }
                }
            }
            if (TextUtils.isEmpty(activeConversationTitle)) activeConversationTitle = "Conversation";
            activeConversationSubtitle = activeConversationIsGroup ? ((List<?>) members).size() + " members" : "Private conversation";
            showConversation();
        });
    }

    @Override
    protected void onDestroy() {
        clearListeners();
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (IllegalArgumentException ignored) { }
        }
        super.onDestroy();
    }

    @Override
    protected void onStart() {
        super.onStart();
        isActivityStarted = true;
        refreshInternetConnection();
        setUserOnline(hasInternetConnection);
        updateConnectionStatus();
        for (PresenceBinding binding : activePresenceBindings) binding.render();
        presenceHandler.removeCallbacks(presenceTick);
        presenceHandler.postDelayed(presenceTick, 20000);
    }

    @Override
    protected void onStop() {
        presenceHandler.removeCallbacks(presenceTick);
        isActivityStarted = false;
        setUserOnline(false);
        updateConnectionStatus();
        for (PresenceBinding binding : activePresenceBindings) binding.render();
        super.onStop();
    }

    private void setUserOnline(boolean online) {
        if (firestore == null || TextUtils.isEmpty(currentUsernameLower)) return;
        Map<String, Object> presence = new HashMap<>();
        boolean connected = online && hasInternetConnection && isActivityStarted;
        presence.put("online", connected);
        if (connected) presence.put("presenceAt", FieldValue.serverTimestamp());
        if (!connected) presence.put("lastSeen", FieldValue.serverTimestamp());
        firestore.collection("profiles").document(currentUsernameLower)
                .set(presence, SetOptions.merge());
    }

    private void registerNetworkCallback() {
        if (connectivityManager == null) return;
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) { refreshConnectionOnMainThread(); }
            @Override public void onLost(Network network) { refreshConnectionOnMainThread(); }
            @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
                refreshConnectionOnMainThread();
            }
        };
        try {
            connectivityManager.registerDefaultNetworkCallback(networkCallback);
        } catch (RuntimeException ignored) { }
    }

    private void refreshConnectionOnMainThread() {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) refreshInternetConnection();
        });
    }

    private void refreshInternetConnection() {
        boolean connected = false;
        if (connectivityManager != null) {
            Network network = connectivityManager.getActiveNetwork();
            NetworkCapabilities capabilities = network != null
                    ? connectivityManager.getNetworkCapabilities(network) : null;
            connected = capabilities != null
                    && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        }
        boolean changed = connected != hasInternetConnection;
        hasInternetConnection = connected;
        updateConnectionStatus();
        if (changed) {
            for (PresenceBinding binding : activePresenceBindings) binding.render();
        }
        if (changed && !TextUtils.isEmpty(currentUsernameLower)) {
            setUserOnline(connected && isActivityStarted);
        }
    }

    private void updateConnectionStatus() {
        if (!hasContentView) return;
        TextView connectionStatus = findViewById(R.id.homeConnectionStatus);
        boolean connected = hasInternetConnection && isActivityStarted;
        if (connectionStatus != null) connectionStatus.setText(connected ? "Online" : "Connecting");
        View ownDot = findViewById(R.id.profileOnlineDot);
        if (ownDot != null) ownDot.setVisibility(connected ? View.VISIBLE : View.GONE);
    }

    private boolean isRemoteUserOnline(DocumentSnapshot profile) {
        return hasInternetConnection && isActivityStarted && profile != null
                && Boolean.TRUE.equals(profile.getBoolean("online")) && isFreshPresence(presenceTime(profile));
    }

    private long presenceTime(DocumentSnapshot profile) {
        Timestamp timestamp = profile.getTimestamp("presenceAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE);
        return timestamp == null ? 0 : timestamp.toDate().getTime();
    }

    private boolean isFreshPresence(long time) {
        long age = System.currentTimeMillis() - time;
        return time > 0 && age >= -10000 && age < PRESENCE_TTL_MS;
    }

    private void clearListeners() {
        activePhotoViewer = null;
        if (chatsListener != null) {
            chatsListener.remove();
            chatsListener = null;
        }
        if (contactsListener != null) {
            contactsListener.remove();
            contactsListener = null;
        }
        if (messagesListener != null) {
            messagesListener.remove();
            messagesListener = null;
        }
        clearPresenceListeners();
    }

    private void clearPresenceListeners() {
        for (ListenerRegistration registration : presenceListeners) registration.remove();
        presenceListeners.clear();
        activePresenceBindings.clear();
    }

    // ---------------- CHAT LIST ----------------

    private void showChats() {
        clearListeners();
        currentScreen = "chats";
        setContentView(R.layout.activity_main);
        installSystemBarInsets();
        setupBottomNavigation();

        Button newConversationButton = findViewById(R.id.newConversationButton);
        newConversationButton.setOnClickListener(v -> showNewConversation());
        ImageButton homeProfileAvatar = findViewById(R.id.homeProfileAvatar);
        homeProfileAvatar.setOnClickListener(v -> showProfile());
        if (homeProfileAvatar.getParent() instanceof View) {
            ((View) homeProfileAvatar.getParent()).setOnClickListener(v -> showProfile());
        }
        updateConnectionStatus();
        String localPhoto = preferences.getString("photo_uri", null);
        if (!TextUtils.isEmpty(localPhoto)) {
            try {
                homeProfileAvatar.setImageURI(Uri.parse(localPhoto));
                homeProfileAvatar.setImageTintList(null);
                homeProfileAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            } catch (Exception ignored) { }
        }
        firestore.collection("profiles").document(currentUsernameLower).get().addOnSuccessListener(profile -> {
            if (!currentScreen.equals("chats") || !profile.exists()) return;
            String encoded = getProfilePhotoValue(profile);
            if (!TextUtils.isEmpty(encoded)) {
                loadPhotoInto(homeProfileAvatar, encoded, () -> homeProfileAvatar.setImageTintList(null));
            }
        });

        searchInput = findViewById(R.id.searchInput);
        LinearLayout conversationsContainer = findViewById(R.id.conversationsContainer);
        TextView emptyChatsText = findViewById(R.id.emptyChatsText);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterConversations(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        chatsListener = firestore.collection("conversations")
                .whereArrayContains("participants", currentUsernameLower)
                .addSnapshotListener((snapshots, error) -> {
                    if (error != null) {
                        emptyChatsText.setVisibility(View.VISIBLE);
                        emptyChatsText.setText("Could not load conversations: " + error.getMessage());
                        return;
                    }

                    clearPresenceListeners();
                    conversationsContainer.removeAllViews();
                    conversationCards.clear();

                    if (snapshots == null || snapshots.isEmpty()) {
                        emptyChatsText.setVisibility(View.VISIBLE);
                        emptyChatsText.setText("No conversations yet. Tap + New to start chatting!");
                        return;
                    }

                    List<DocumentSnapshot> docs = new ArrayList<>(snapshots.getDocuments());
                    Collections.sort(docs, (a, b) -> {
                        Timestamp ta = a.getTimestamp("lastMessageAt");
                        Timestamp tb = b.getTimestamp("lastMessageAt");
                        long ma = ta != null ? ta.toDate().getTime() : 0L;
                        long mb = tb != null ? tb.toDate().getTime() : 0L;
                        return Long.compare(mb, ma);
                    });

                    emptyChatsText.setVisibility(View.GONE);

                    for (DocumentSnapshot doc : docs) {
                        View card = buildConversationCard(doc);
                        conversationCards.add(card);
                        conversationsContainer.addView(card);
                    }

                    if (searchInput != null) {
                        filterConversations(searchInput.getText().toString());
                    }
                });
    }

    @SuppressWarnings("unchecked")
    private View buildConversationCard(DocumentSnapshot doc) {
        String conversationId = doc.getId();
        String type = doc.getString("type");
        boolean isGroup = "group".equals(type);

        Map<String, Object> participantNamesRaw =
                (Map<String, Object>) doc.get("participantNames");
        List<String> participants = (List<String>) doc.get("participants");

        String title = doc.getString("title");
        String otherUsernameLower = null;
        if (!isGroup && participants != null) {
            for (String member : participants) {
                if (!member.equals(currentUsernameLower)) {
                    otherUsernameLower = member;
                    if (participantNamesRaw != null && participantNamesRaw.get(member) != null) {
                        title = String.valueOf(participantNamesRaw.get(member));
                    } else if (TextUtils.isEmpty(title)) {
                        title = member;
                    }
                    break;
                }
            }
        }
        if (TextUtils.isEmpty(title)) {
            title = isGroup ? "Group conversation" : "Conversation";
        }

        String subtitle;
        if (isGroup && participants != null) {
            subtitle = participants.size() + " members";
        } else {
            subtitle = "Private conversation";
        }

        String lastMessage = doc.getString("lastMessage");
        Object hiddenLastFor = doc.get("hiddenLastFor");
        if (hiddenLastFor instanceof List && ((List<?>) hiddenLastFor).contains(currentUsernameLower)) {
            lastMessage = "Message deleted for you";
        }
        String lastSender = doc.getString("lastMessageSender");
        String preview;
        if (TextUtils.isEmpty(lastMessage)) {
            preview = "No messages yet — say hi!";
        } else if (!TextUtils.isEmpty(lastSender) && lastSender.equalsIgnoreCase(currentUsername)) {
            preview = "You: " + lastMessage;
        } else if (isGroup && !TextUtils.isEmpty(lastSender)) {
            preview = lastSender + ": " + lastMessage;
        } else {
            preview = lastMessage;
        }

        String timeText = formatTimestamp(doc.getTimestamp("lastMessageAt"));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackgroundResource(R.drawable.bg_chat_item);
        card.setClickable(true);
        card.setFocusable(true);

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        cardParams.bottomMargin = dp(10);
        card.setLayoutParams(cardParams);

        AvatarBadge avatar = new AvatarBadge(title, null, false, isGroup, 48, 14);
        if (isGroup) avatar.setPhoto(doc.getString("photoUrl"));
        if (!isGroup && !TextUtils.isEmpty(otherUsernameLower)) {
            String username = otherUsernameLower;
            avatar.root.setOnClickListener(v -> showOtherProfile(username));
        }

        LinearLayout textCol = new LinearLayout(this);
        LinearLayout.LayoutParams colParams = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        );
        colParams.setMarginStart(dp(12));
        colParams.setMarginEnd(dp(8));
        textCol.setLayoutParams(colParams);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.app_text));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        titleView.setTypeface(null, Typeface.BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);

        TextView previewView = new TextView(this);
        previewView.setText(preview);
        previewView.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.app_muted));
        previewView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        previewView.setSingleLine(false);
        previewView.setMaxLines(Integer.MAX_VALUE);
        previewView.setEllipsize(null);
        LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        previewParams.topMargin = dp(4);
        previewView.setLayoutParams(previewParams);

        textCol.addView(titleView);
        textCol.addView(previewView);

        TextView timeView = new TextView(this);
        timeView.setText(timeText);
        timeView.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.app_muted));
        timeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);

        card.addView(avatar.root);
        card.addView(textCol);
        card.addView(timeView);

        final String finalTitle = title;
        final String finalSubtitle = subtitle;
        final String finalOtherUsernameLower = otherUsernameLower;
        if (!isGroup && !TextUtils.isEmpty(finalOtherUsernameLower)) {
            PresenceBinding binding = new PresenceBinding(avatar, null, false);
            activePresenceBindings.add(binding);
            ListenerRegistration presenceListener = firestore.collection("profiles")
                    .document(finalOtherUsernameLower)
                    .addSnapshotListener((profile, error) -> {
                        if (error == null && profile != null && profile.exists()) {
                            avatar.setPhoto(getProfilePhotoValue(profile));
                            String display = profile.getString("displayName");
                            if (!TextUtils.isEmpty(display)) titleView.setText(display);
                            binding.updatePresence(profile);
                        }
                    });
            presenceListeners.add(presenceListener);
        }
        card.setOnClickListener(v -> {
            activeConversationId = conversationId;
            activeConversationTitle = finalTitle;
            activeConversationSubtitle = finalSubtitle;
            activeConversationIsGroup = isGroup;
            activeConversationOtherUsernameLower = finalOtherUsernameLower;
            showConversation();
        });

        return card;
    }

    // ---------------- CONTACTS ----------------

    private void showContacts() {
        clearListeners();
        currentScreen = "contacts";
        setContentView(R.layout.activity_contacts);
        installSystemBarInsets();
        setupBottomNavigation();

        LinearLayout contactsContainer = findViewById(R.id.contactsContainer);
        TextView emptyContactsText = findViewById(R.id.emptyContactsText);

        EditText usernameInput = findViewById(R.id.usernameSearchInput);
        Button searchButton = findViewById(R.id.searchUserButton);
        Button phoneContactsButton = findViewById(R.id.findPhoneContactsButton);
        findViewById(R.id.scanQrCodeButton).setOnClickListener(v -> {
            com.journeyapps.barcodescanner.ScanOptions options = new com.journeyapps.barcodescanner.ScanOptions();
            options.setDesiredBarcodeFormats(com.journeyapps.barcodescanner.ScanOptions.QR_CODE);
            options.setPrompt("Scan a ChatApp connect QR code");
            options.setBeepEnabled(false);
            options.setOrientationLocked(false);
            qrScanner.launch(options);
        });
        emptyContactsText.setText("Search by username to find someone and start a chat.");
        searchButton.setOnClickListener(v -> {
            String enteredUsername = usernameInput.getText().toString().trim();
            if (enteredUsername.startsWith("@")) enteredUsername = enteredUsername.substring(1);
            if (enteredUsername.isEmpty()) {
                usernameInput.setError("Enter a username");
                return;
            }
            contactsContainer.removeAllViews();
            emptyContactsText.setVisibility(View.VISIBLE);
            emptyContactsText.setText("Searching...");
            final String username = enteredUsername;
            String key = username.toLowerCase(Locale.ROOT);
            findProfileByUsername(key)
                    .addOnSuccessListener(doc -> {
                        if (!currentScreen.equals("contacts")) return;
                        ContactEntry entry = contactFromProfile(doc);
                        contactsContainer.removeAllViews();
                        if (entry == null || !isUsernameSearchEnabled(doc)) {
                            emptyContactsText.setVisibility(View.VISIBLE);
                            emptyContactsText.setText("No account found for @" + username + ".");
                        } else {
                            emptyContactsText.setVisibility(View.GONE);
                            contactsContainer.addView(buildContactCard(entry));
                        }
                    })
                    .addOnFailureListener(e -> {
                        emptyContactsText.setVisibility(View.VISIBLE);
                        emptyContactsText.setText("Search failed: " + e.getMessage());
                    });
        });
        phoneContactsButton.setOnClickListener(v -> {
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.READ_CONTACTS)
                    == PackageManager.PERMISSION_GRANTED) {
                loadSavedPhoneContacts();
            } else {
                contactsPermission.launch(android.Manifest.permission.READ_CONTACTS);
            }
        });
    }

    private void loadSavedPhoneContacts() {
        LinearLayout container = findViewById(R.id.contactsContainer);
        TextView empty = findViewById(R.id.emptyContactsText);
        if (container == null || empty == null) return;
        container.removeAllViews();
        empty.setVisibility(View.VISIBLE);
        empty.setText("Checking saved phone contacts...");
        android.database.Cursor cursor = getContentResolver().query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER},
                null, null, null);
        if (cursor == null) {
            empty.setText("Could not read phone contacts.");
            return;
        }
        java.util.Set<String> numbers = new java.util.HashSet<>();
        try {
            int index = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER);
            while (cursor.moveToNext()) {
                if (index >= 0) {
                    String number = cursor.getString(index);
                    if (!TextUtils.isEmpty(number)) {
                        String normalized = normalizePhone(number);
                        if (!TextUtils.isEmpty(normalized)) numbers.add(normalized);
                    }
                }
            }
        } finally {
            cursor.close();
        }
        if (numbers.isEmpty()) {
            empty.setText("No saved phone numbers were found.");
            return;
        }
        final int[] pending = {numbers.size()};
        final java.util.Set<String> shown = new java.util.HashSet<>();
        for (String number : numbers) {
            firestore.collection("phone_users").whereEqualTo("phoneDigits", number).get()
                    .addOnSuccessListener(matches -> {
                        for (DocumentSnapshot match : matches.getDocuments()) {
                            String usernameLower = match.getString("usernameLower");
                            if (TextUtils.isEmpty(usernameLower) || !shown.add(usernameLower)) continue;
                            firestore.collection("profiles").document(usernameLower).get()
                                    .addOnSuccessListener(profile -> {
                                        ContactEntry entry = contactFromProfile(profile, true);
                                        if (entry != null && currentScreen.equals("contacts")) {
                                            empty.setVisibility(View.GONE);
                                            container.addView(buildContactCard(entry));
                                        }
                                    });
                        }
                        if (--pending[0] == 0 && shown.isEmpty()) {
                            empty.setVisibility(View.VISIBLE);
                            empty.setText("None of your saved phone contacts are using ChatApp yet.");
                        }
                    })
                    .addOnFailureListener(e -> {
                        if (--pending[0] == 0 && shown.isEmpty()) {
                            empty.setVisibility(View.VISIBLE);
                            empty.setText("Could not match phone contacts: " + e.getMessage());
                        }
                    });
        }
    }

    private View buildContactCard(ContactEntry entry) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackgroundResource(R.drawable.bg_chat_item);
        card.setClickable(true);
        card.setFocusable(true);

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        cardParams.bottomMargin = dp(10);
        card.setLayoutParams(cardParams);

        AvatarBadge avatar = new AvatarBadge(entry.displayName, entry.photoBase64,
                entry.online, false, 46, 13);
        avatar.root.setOnClickListener(v -> showOtherProfile(entry.usernameLower));

        LinearLayout textCol = new LinearLayout(this);
        LinearLayout.LayoutParams colParams = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        );
        colParams.setMarginStart(dp(12));
        textCol.setLayoutParams(colParams);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView nameView = new TextView(this);
        nameView.setText(entry.displayName);
        nameView.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.app_text));
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        nameView.setTypeface(null, Typeface.BOLD);

        String meta = !hasInternetConnection ? "Connecting"
                : entry.online ? "Online" : "Last seen recently";
        TextView statusView = new TextView(this);
        statusView.setText(meta);
        statusView.setTextColor(hasInternetConnection && entry.online ? 0xFF32845A : ContextCompat.getColor(MainActivity.this, R.color.app_muted));
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        statusParams.topMargin = dp(3);
        statusView.setLayoutParams(statusParams);

        textCol.addView(nameView);
        textCol.addView(statusView);

        PresenceBinding binding = new PresenceBinding(avatar, statusView, entry.online);
        activePresenceBindings.add(binding);

        ListenerRegistration presenceListener = firestore.collection("profiles")
                .document(entry.usernameLower)
                .addSnapshotListener((profile, error) -> {
                    if (error != null || profile == null || !profile.exists()) return;
                    avatar.setPhoto(getProfilePhotoValue(profile));
                    binding.updatePresence(profile);
                });
        presenceListeners.add(presenceListener);

        TextView chatLabel = new TextView(this);
        chatLabel.setText("Chat ›");
        chatLabel.setTextColor(ContextCompat.getColor(this, R.color.theme_link));
        chatLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        chatLabel.setTypeface(null, Typeface.BOLD);

        card.addView(avatar.root);
        card.addView(textCol);
        card.addView(chatLabel);

        card.setOnClickListener(v -> openOrCreatePrivateConversation(entry));
        return card;
    }

    // ---------------- PROFILE ----------------

    private void showProfile() {
        clearListeners();
        currentScreen = "profile";
        setContentView(R.layout.activity_profile);
        installSystemBarInsets();
        setupBottomNavigation();

        TextView avatarText = findViewById(R.id.profileAvatarText);
        ImageView avatarImage = findViewById(R.id.profileAvatarImage);
        View ownOnlineDot = findViewById(R.id.profileOnlineDot);
        View avatarFrame = findViewById(R.id.profileAvatarFrame);
        Button photoButton = findViewById(R.id.changeProfilePhotoButton);
        Button settingsButton = findViewById(R.id.openSettingsButton);
        TextView accountInfo = findViewById(R.id.profileAccountInfo);

        String savedName = preferences.getString("name", currentUsername);

        if (!TextUtils.isEmpty(currentUsername) && !TextUtils.isEmpty(currentPhone)) {
            accountInfo.setText("@" + currentUsername + "\n" + currentPhone);
        } else if (!TextUtils.isEmpty(currentUsername)) {
            accountInfo.setText("@" + currentUsername);
        } else if (!TextUtils.isEmpty(currentPhone)) {
            accountInfo.setText(currentPhone);
        } else {
            accountInfo.setText("");
        }

        avatarText.setText(initialOf(!TextUtils.isEmpty(savedName) ? savedName : currentUsername));
        ownOnlineDot.setVisibility(View.GONE);
        String photoUri = preferences.getString("photo_uri", null);
        if (!TextUtils.isEmpty(photoUri)) {
            try {
                avatarImage.setImageURI(Uri.parse(photoUri));
                avatarImage.setVisibility(View.VISIBLE);
                avatarText.setVisibility(View.GONE);
            } catch (Exception ignored) { }
        }
        photoButton.setOnClickListener(v -> photoPicker.launch(new String[]{"image/*"}));
        settingsButton.setOnClickListener(v -> showSettings());
        findViewById(R.id.myQrCodeButton).setOnClickListener(v -> showMyQrCode());
        bindProfilePhotos(currentUsernameLower, true, (FrameLayout) avatarFrame, avatarImage, avatarText, ownOnlineDot);

    }

    private void bindProfilePhotos(String username, boolean own, FrameLayout avatarFrame,
                                   ImageView avatarImage, TextView avatarText, View onlineDot) {
        FrameLayout header = findViewById(R.id.pageHeader);
        List<ProfilePhotoViewer.Photo> uploaded = new ArrayList<>();
        String[] primary = {null};
        boolean[] loading = {true};
        boolean[] failed = {false};
        ProfilePhotoViewer viewer = new ProfilePhotoViewer(this, header, avatarFrame, own,
                new ProfilePhotoViewer.Actions() {
                    @Override public void load(ImageView image, String url,
                                               java.util.function.Consumer<Boolean> finished) {
                        loadViewerPhoto(image, url, finished);
                    }
                    @Override public void delete(ProfilePhotoViewer.Photo photo) {
                        if (own) confirmDeleteProfilePhoto(photo, new ArrayList<>(uploaded));
                    }
                    @Override public void select(ProfilePhotoViewer.Photo photo) {
                        if (own) setPrimaryProfilePhoto(photo.url, avatarImage, avatarText);
                    }
                    @Override public void save(ProfilePhotoViewer.Photo photo) { savePhoto(photo.url); }
                });
        activePhotoViewer = viewer;
        DocumentReference profile = firestore.collection("profiles").document(username);
        presenceListeners.add(profile.addSnapshotListener((doc, error) -> {
            if (activePhotoViewer != viewer) return;
            if (error == null && doc != null && doc.exists()) {
                primary[0] = getProfilePhotoValue(doc);
                if (!TextUtils.isEmpty(primary[0])) {
                    setProfileImage(avatarImage, avatarText, primary[0]);
                } else {
                    avatarImage.setTag(null);
                    avatarImage.setVisibility(View.GONE);
                    avatarText.setVisibility(View.VISIBLE);
                }
                onlineDot.setVisibility((own ? hasInternetConnection && isActivityStarted
                        : isRemoteUserOnline(doc)) ? View.VISIBLE : View.GONE);
            }
            viewer.update(primary[0], uploaded, loading[0], failed[0]);
        }));
        presenceListeners.add(profile.collection("photos").orderBy("createdAt", Query.Direction.DESCENDING)
                .addSnapshotListener((snapshot, error) -> {
                    if (activePhotoViewer != viewer) return;
                    loading[0] = false;
                    failed[0] = error != null;
                    if (snapshot != null && error == null) {
                        uploaded.clear();
                        for (DocumentSnapshot photo : snapshot.getDocuments()) {
                            String url = photo.getString("url");
                            if (!TextUtils.isEmpty(url)) uploaded.add(new ProfilePhotoViewer.Photo(photo.getId(), url));
                        }
                    }
                    viewer.update(primary[0], uploaded, loading[0], failed[0]);
                }));
    }

    private void showOtherProfile(String username) {
        if (TextUtils.isEmpty(username)) return;
        viewedProfileFrom = currentScreen;
        clearListeners();
        currentScreen = "other_profile";
        setContentView(R.layout.activity_profile);
        installSystemBarInsets();
        FrameLayout header = findViewById(R.id.pageHeader);
        FrameLayout avatarFrame = findViewById(R.id.profileAvatarFrame);
        ImageView image = findViewById(R.id.profileAvatarImage);
        TextView fallback = findViewById(R.id.profileAvatarText);
        View dot = findViewById(R.id.profileOnlineDot);
        fallback.setText(initialOf(username));
        findViewById(R.id.changeProfilePhotoButton).setVisibility(View.GONE);
        Button startChat = findViewById(R.id.openSettingsButton);
        startChat.setText("Start chat");
        startChat.setVisibility(View.VISIBLE);
        startChat.setEnabled(false);
        findViewById(R.id.myQrCodeButton).setVisibility(View.GONE);
        View nav = findViewById(R.id.navChats);
        ((View) nav.getParent()).setVisibility(View.GONE);
        TextView info = findViewById(R.id.profileAccountInfo);
        info.setText("@" + username);
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextColor(0xFFFFFFFF);
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 36);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("Back");
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.START);
        params.setMarginStart(dp(12));
        header.addView(back, params);
        back.setOnClickListener(v -> closeOtherProfile());
        bindProfilePhotos(username, false, avatarFrame, image, fallback, dot);
        presenceListeners.add(firestore.collection("profiles").document(username).addSnapshotListener((profile, error) -> {
            if (error == null && profile != null && profile.exists()) {
                String display = profile.getString("username");
                if (!TextUtils.isEmpty(display)) info.setText("@" + display);
                ContactEntry entry = contactFromProfile(profile, true);
                if (entry != null) {
                    startChat.setEnabled(true);
                    startChat.setOnClickListener(v -> openOrCreatePrivateConversation(entry));
                }
            }
        }));
    }

    private void showMyQrCode() {
        try {
            Bitmap qr = ConnectQr.image(currentUsernameLower);
            FrameLayout container = new FrameLayout(this);
            container.setPadding(dp(20), dp(12), dp(20), dp(12));
            ImageView image = new ImageView(this);
            image.setImageBitmap(qr);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setContentDescription("Your ChatApp connect QR code");
            int size = Math.min(dp(300), getResources().getDisplayMetrics().widthPixels - dp(72));
            container.addView(image, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
            new AlertDialog.Builder(this).setTitle("My QR code").setView(container)
                    .setNegativeButton("Close", null)
                    .setNeutralButton("Save", (dialog, which) -> saveQrPicker.launch("ChatApp-QR.png"))
                    .setPositiveButton("Share", (dialog, which) -> shareConnectQr(qr)).show();
        } catch (Exception error) {
            Toast.makeText(this, "Could not create QR code.", Toast.LENGTH_SHORT).show();
        }
    }

    private void saveConnectQr(Uri destination) {
        try (java.io.OutputStream out = getContentResolver().openOutputStream(destination)) {
            if (out == null || !ConnectQr.image(currentUsernameLower).compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw new java.io.IOException("Could not write QR code");
            }
            Toast.makeText(this, "QR code saved.", Toast.LENGTH_SHORT).show();
        } catch (Exception error) {
            Toast.makeText(this, "Could not save QR code.", Toast.LENGTH_SHORT).show();
        }
    }

    private void shareConnectQr(Bitmap qr) {
        try {
            java.io.File folder = new java.io.File(getCacheDir(), "qr");
            if (!folder.exists() && !folder.mkdirs()) throw new java.io.IOException("Cannot create QR file");
            java.io.File file = new java.io.File(folder, "ChatApp-QR.png");
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
                if (!qr.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new java.io.IOException("Cannot write QR file");
            }
            Uri uri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".qrfiles", file);
            Intent share = new Intent(Intent.ACTION_SEND).setType("image/png")
                    .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            share.setClipData(android.content.ClipData.newUri(getContentResolver(), "ChatApp QR code", uri));
            startActivity(Intent.createChooser(share, "Share QR code"));
        } catch (Exception error) {
            Toast.makeText(this, "Could not share QR code.", Toast.LENGTH_SHORT).show();
        }
    }

    private void connectFromQr(String contents) {
        String id = ConnectQr.accountId(contents);
        if (id == null) { Toast.makeText(this, "This is not a ChatApp connect QR code.", Toast.LENGTH_SHORT).show(); return; }
        if (id.equals(currentUsernameLower)) { Toast.makeText(this, "This is your QR code.", Toast.LENGTH_SHORT).show(); return; }
        firestore.collection("profiles").document(id).get().addOnSuccessListener(profile -> {
            if (isFinishing() || isDestroyed()) return;
            if (!profile.exists() || !isUsernameSearchEnabled(profile) || contactFromProfile(profile, true) == null) {
                Toast.makeText(this, "This account is unavailable for QR connection.", Toast.LENGTH_SHORT).show();
                return;
            }
            showOtherProfile(id);
        }).addOnFailureListener(error -> Toast.makeText(this, "Could not load this account.", Toast.LENGTH_SHORT).show());
    }

    private void closeOtherProfile() {
        if ("conversation".equals(viewedProfileFrom)) showConversation();
        else if ("contacts".equals(viewedProfileFrom)) showContacts();
        else showChats();
    }

    private void confirmDeleteProfilePhoto(ProfilePhotoViewer.Photo photo, List<ProfilePhotoViewer.Photo> uploaded) {
        new AlertDialog.Builder(this).setTitle("Delete profile photo?")
                .setMessage("This removes the photo from your profile.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> {
                    DocumentReference profile = firestore.collection("profiles").document(currentUsernameLower);
                    firestore.runTransaction(transaction -> {
                        DocumentSnapshot current = transaction.get(profile);
                        if (photo.id != null) transaction.delete(profile.collection("photos").document(photo.id));
                        if (TextUtils.equals(photo.url, getProfilePhotoValue(current))) {
                            String next = null;
                            for (ProfilePhotoViewer.Photo candidate : uploaded) {
                                if (!TextUtils.equals(candidate.url, photo.url)) {
                                    next = candidate.url;
                                    break;
                                }
                            }
                            Map<String, Object> update = new HashMap<>();
                            update.put("photoUrl", next != null ? next : FieldValue.delete());
                            update.put("photoBase64", FieldValue.delete());
                            transaction.update(profile, update);
                        }
                        return null;
                    }).addOnSuccessListener(unused -> {
                        preferences.edit().remove("photo_uri").apply();
                        Toast.makeText(this, "Profile photo removed.", Toast.LENGTH_SHORT).show();
                    }).addOnFailureListener(error -> Toast.makeText(this,
                            "Could not delete photo: " + error.getMessage(), Toast.LENGTH_SHORT).show());
                }).show();
    }

    private void loadViewerPhoto(ImageView image, String url, java.util.function.Consumer<Boolean> finished) {
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Bitmap cached = viewerCache.get(url);
        if (cached != null) {
            image.setImageBitmap(cached);
            finished.accept(true);
            return;
        }
        if (url.startsWith("gs://")) {
            try {
                FirebaseStorage.getInstance().getReferenceFromUrl(url).getBytes(20L * 1024 * 1024)
                        .addOnSuccessListener(bytes -> decodeViewerPhoto(image, url, bytes, finished))
                        .addOnFailureListener(error -> finished.accept(false));
            } catch (IllegalArgumentException error) {
                finished.accept(false);
            }
            return;
        }
        PHOTO_DOWNLOADS.execute(() -> {
            try {
                byte[] bytes = url.startsWith("https://") ? CloudinaryPhotos.download(url)
                        : android.util.Base64.decode(url, android.util.Base64.DEFAULT);
                decodeViewerPhoto(image, url, bytes, finished);
            } catch (Exception error) {
                runOnUiThread(() -> finished.accept(false));
            }
        });
    }

    private void decodeViewerPhoto(ImageView image, String url, byte[] bytes,
                                   java.util.function.Consumer<Boolean> finished) {
        PHOTO_DOWNLOADS.execute(() -> {
            Bitmap bitmap = decodePhotoBitmap(bytes, 2048);
            if (bitmap != null) {
                try {
                    android.media.ExifInterface exif = new android.media.ExifInterface(
                            new java.io.ByteArrayInputStream(bytes));
                    int orientation = exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
                    int rotation = orientation == 6 ? 90 : orientation == 3 ? 180 : orientation == 8 ? 270 : 0;
                    if (rotation != 0) {
                        android.graphics.Matrix matrix = new android.graphics.Matrix();
                        matrix.postRotate(rotation);
                        bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
                    }
                } catch (Exception ignored) { }
                viewerCache.put(url, bitmap);
            }
            Bitmap result = bitmap;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (result != null) image.setImageBitmap(result);
                finished.accept(result != null);
            });
        });
    }

    private void showSettings() {
        clearListeners();
        currentScreen = "settings";
        setContentView(R.layout.activity_settings);
        installSystemBarInsets();
        setupBottomNavigation();

        SwitchMaterial darkModeSwitch = findViewById(R.id.darkModeSwitch);
        SwitchMaterial notificationsSwitch = findViewById(R.id.notificationsSwitch);
        SwitchMaterial usernameSearchSwitch = findViewById(R.id.usernameSearchEnabled);
        Button doneButton = findViewById(R.id.settingsDoneButton);
        Button logoutButton = findViewById(R.id.settingsLogoutButton);
        findViewById(R.id.changeUsernameButton).setOnClickListener(v -> showChangeUsername());

        darkModeSwitch.setChecked(preferences.getBoolean("dark_mode", false));
        notificationsSwitch.setChecked(preferences.getBoolean("notifications_enabled", true));
        usernameSearchSwitch.setChecked(preferences.getBoolean("username_search_enabled", true));

        darkModeSwitch.setOnCheckedChangeListener((button, enabled) -> {
            preferences.edit().putBoolean("dark_mode", enabled).apply();
            AppCompatDelegate.setDefaultNightMode(enabled
                    ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
        });

        notificationsSwitch.setOnCheckedChangeListener((button, enabled) -> {
            preferences.edit().putBoolean("notifications_enabled", enabled).apply();
            if (enabled && !ChatNotifications.permitted(this)) requestNotificationPermission();
            ChatNotifications.register(this);
        });

        firestore.collection("profiles").document(currentUsernameLower).get()
                .addOnSuccessListener(doc -> {
                    if (currentScreen.equals("settings") && doc.exists()) {
                        Boolean enabled = doc.getBoolean("usernameSearchEnabled");
                        if (enabled != null) {
                            usernameSearchSwitch.setChecked(enabled);
                            preferences.edit().putBoolean("username_search_enabled", enabled).apply();
                        }
                    }
                });

        usernameSearchSwitch.setOnCheckedChangeListener((button, enabled) -> {
            preferences.edit().putBoolean("username_search_enabled", enabled).apply();
            Map<String, Object> update = new HashMap<>();
            update.put("usernameSearchEnabled", enabled);
            update.put("updatedAt", FieldValue.serverTimestamp());
            firestore.collection("profiles").document(currentUsernameLower)
                    .set(update, SetOptions.merge())
                    .addOnFailureListener(error -> Toast.makeText(this,
                            "Could not save discovery setting: " + error.getMessage(), Toast.LENGTH_SHORT).show());
        });

        doneButton.setOnClickListener(v -> showProfile());
        logoutButton.setOnClickListener(v -> logout());
    }

    private com.google.android.gms.tasks.Task<DocumentSnapshot> findProfileByUsername(String key) {
        return firestore.collection("users").document(key).get().continueWithTask(task -> {
            if (!task.isSuccessful()) throw task.getException();
            DocumentSnapshot user = task.getResult();
            if (user == null || !user.exists() || !key.equals(user.getString("usernameLower"))) {
                return com.google.android.gms.tasks.Tasks.forResult(null);
            }
            String id = user.getString("accountId");
            return firestore.collection("profiles").document(TextUtils.isEmpty(id) ? key : id).get();
        });
    }

    private void showChangeUsername() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(currentUsername);
        input.setSelection(input.length());
        FrameLayout container = new FrameLayout(this);
        container.setPadding(dp(20), dp(8), dp(20), 0);
        container.addView(input);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Change username")
                .setView(container).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            if (!name.matches("[a-zA-Z0-9_]{3,20}")) {
                input.setError("Use 3–20 letters, numbers or underscores");
                return;
            }
            if (name.equals(currentUsername)) { dialog.dismiss(); return; }
            String key = name.toLowerCase(Locale.ROOT);
            String accountId = currentUsernameLower;
            String oldKey = currentUsername.toLowerCase(Locale.ROOT);
            DocumentReference stable = firestore.collection("users").document(accountId);
            DocumentReference target = firestore.collection("users").document(key);
            DocumentReference profile = firestore.collection("profiles").document(accountId);
            String uid = SessionManager.getUid(this);
            DocumentReference phone = firestore.collection("phone_users").document(uid);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            firestore.runTransaction(tx -> {
                DocumentSnapshot original = tx.get(stable);
                DocumentSnapshot existing = tx.get(target);
                DocumentSnapshot profileDoc = tx.get(profile);
                if (!original.exists() || !profileDoc.exists()) throw new IllegalStateException("Account unavailable");
                if (existing.exists() && !key.equals(accountId) && !key.equals(oldKey)) {
                    throw new IllegalStateException("That username is already taken");
                }
                Map<String, Object> user = new HashMap<>(original.getData());
                user.put("username", name);
                user.put("usernameLower", key);
                user.put("accountId", accountId);
                tx.set(stable, user);
                if (!key.equals(accountId)) tx.set(target, user);
                if (!oldKey.equals(accountId) && !oldKey.equals(key)) tx.delete(firestore.collection("users").document(oldKey));
                Map<String, Object> changes = new HashMap<>();
                changes.put("username", name);
                if (TextUtils.equals(profileDoc.getString("displayName"), currentUsername)) changes.put("displayName", name);
                changes.put("updatedAt", FieldValue.serverTimestamp());
                tx.update(profile, changes);
                tx.update(phone, "username", name, "usernameLower", accountId);
                return null;
            }).addOnSuccessListener(unused -> {
                if (TextUtils.equals(preferences.getString("name", ""), currentUsername)) {
                    preferences.edit().putString("name", name).apply();
                }
                currentUsername = name;
                SessionManager.saveSession(this, uid, name, currentPhone, accountId);
                dialog.dismiss();
                Toast.makeText(this, "Username updated.", Toast.LENGTH_SHORT).show();
            }).addOnFailureListener(error -> {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                input.setError(error.getMessage() != null ? error.getMessage() : "Could not change username");
            });
        }));
        dialog.show();
    }

    private void logout() {
        setUserOnline(false);
        ChatNotifications.unregister(this);
        clearListeners();
        FirebaseAuth.getInstance().signOut();
        SessionManager.clearSession(this);
        preferences.edit().clear().apply();
        Intent intent = new Intent(MainActivity.this, WelcomeActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    @SuppressWarnings("unchecked")
    private void showGroupManagement() {
        if (!activeConversationIsGroup || TextUtils.isEmpty(activeConversationId)) return;
        clearListeners();
        currentScreen = "group_management";
        setContentView(R.layout.activity_group_management);
        installSystemBarInsets();
        setupBottomNavigation();

        EditText titleInput = findViewById(R.id.groupTitleInput);
        EditText memberInput = findViewById(R.id.groupMemberUsernameInput);
        LinearLayout membersContainer = findViewById(R.id.groupMembersContainer);
        TextView status = findViewById(R.id.groupManagementStatus);
        Button renameButton = findViewById(R.id.renameGroupButton);
        Button addMemberButton = findViewById(R.id.addGroupMemberButton);
        Button muteButton = findViewById(R.id.muteGroupButton);
        Button leaveButton = findViewById(R.id.leaveGroupButton);
        Button deleteButton = findViewById(R.id.deleteGroupButton);
        ImageView groupPhoto = findViewById(R.id.groupPhotoImage);
        FrameLayout groupAvatar = findViewById(R.id.groupAvatarFrame);
        TextView groupFallback = findViewById(R.id.groupAvatarText);
        groupFallback.setText(initialOf(activeConversationTitle));
        findViewById(R.id.changeGroupPhotoButton).setOnClickListener(v -> pickConversationPhoto(true));
        bindGroupPhotos(activeConversationId, groupAvatar, groupPhoto, groupFallback);
        deleteButton.setVisibility(View.GONE);
        leaveButton.setVisibility(View.GONE);
        TextView backButton = findViewById(R.id.groupManagementBack);
        backButton.setOnClickListener(v -> showConversation());

        boolean muted = preferences.getBoolean("muted_group_" + activeConversationId, false);
        muteButton.setText(muted ? "Unmute group" : "Mute group");
        muteButton.setOnClickListener(v -> {
            boolean newMuted = !preferences.getBoolean("muted_group_" + activeConversationId, false);
            preferences.edit().putBoolean("muted_group_" + activeConversationId, newMuted).apply();
            muteButton.setText(newMuted ? "Unmute group" : "Mute group");
        });

        refreshGroupManagement(titleInput, membersContainer, status);

        renameButton.setOnClickListener(v -> {
            String newTitle = titleInput.getText().toString().trim();
            if (newTitle.isEmpty()) {
                titleInput.setError("Enter a group name");
                return;
            }
            firestore.collection("conversations").document(activeConversationId)
                    .update("title", newTitle, "updatedAt", FieldValue.serverTimestamp())
                    .addOnSuccessListener(unused -> {
                        activeConversationTitle = newTitle;
                        status.setText("Group name updated.");
                    })
                    .addOnFailureListener(error -> status.setText("Could not rename group: " + error.getMessage()));
        });

        addMemberButton.setOnClickListener(v -> {
            String enteredUsername = memberInput.getText().toString().trim();
            if (enteredUsername.startsWith("@")) enteredUsername = enteredUsername.substring(1);
            if (enteredUsername.isEmpty()) {
                memberInput.setError("Enter a username");
                return;
            }
            final String username = enteredUsername;
            String key = username.toLowerCase(Locale.ROOT);
            status.setText("Adding member...");
            findProfileByUsername(key).addOnSuccessListener(profile -> {
                ContactEntry entry = contactFromProfile(profile);
                if (entry == null) {
                    status.setText("No discoverable account found for @" + username + ".");
                    return;
                }
                DocumentReference groupRef = firestore.collection("conversations").document(activeConversationId);
                groupRef.get().addOnSuccessListener(group -> {
                    List<String> participants = (List<String>) group.get("participants");
                    if (participants == null) participants = new ArrayList<>();
                    if (participants.contains(entry.usernameLower)) {
                        status.setText("That person is already in the group.");
                        return;
                    }
                    List<String> updatedParticipants = new ArrayList<>(participants);
                    updatedParticipants.add(entry.usernameLower);
                    Map<String, Object> names = (Map<String, Object>) group.get("participantNames");
                    Map<String, Object> updatedNames = names == null ? new HashMap<>() : new HashMap<>(names);
                    updatedNames.put(entry.usernameLower, entry.displayName);
                    groupRef.update("participants", updatedParticipants, "participantNames", updatedNames,
                                    "updatedAt", FieldValue.serverTimestamp())
                            .addOnSuccessListener(unused -> {
                                memberInput.setText("");
                                status.setText("Member added.");
                                refreshGroupManagement(titleInput, membersContainer, status);
                            })
                            .addOnFailureListener(error -> status.setText("Could not add member: " + error.getMessage()));
                }).addOnFailureListener(error -> status.setText("Could not load group: " + error.getMessage()));
            }).addOnFailureListener(error -> status.setText("Could not find username: " + error.getMessage()));
        });

        leaveButton.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Leave this group?")
                .setMessage("You can be added again by a group member.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Leave", (dialog, which) -> removeGroupMember(currentUsernameLower, true))
                .show());

        deleteButton.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Delete group for everyone?")
                .setMessage("This removes the group and its messages for all members.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete group", (dialog, which) -> deleteGroupAsCreator())
                .show());
    }

    @SuppressWarnings("unchecked")
    private void refreshGroupManagement(EditText titleInput, LinearLayout membersContainer, TextView status) {
        firestore.collection("conversations").document(activeConversationId).get()
                .addOnSuccessListener(group -> {
                    if (!currentScreen.equals("group_management") || !group.exists()) return;
                    String title = group.getString("title");
                    if (title != null) {
                        titleInput.setText(title);
                        activeConversationTitle = title;
                    }
                    List<String> participants = (List<String>) group.get("participants");
                    boolean creator = isGroupCreator(group);
                    findViewById(R.id.deleteGroupButton).setVisibility(creator ? View.VISIBLE : View.GONE);
                    findViewById(R.id.leaveGroupButton).setVisibility(creator ? View.GONE : View.VISIBLE);
                    activeConversationSubtitle = (participants == null ? 0 : participants.size()) + " members";
                    Map<String, Object> names = (Map<String, Object>) group.get("participantNames");
                    membersContainer.removeAllViews();
                    if (participants == null) return;
                    for (String username : participants) {
                        LinearLayout row = new LinearLayout(this);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setPadding(dp(12), dp(8), dp(8), dp(8));
                        row.setBackgroundResource(R.drawable.bg_chat_item);
                        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        rowParams.bottomMargin = dp(6);
                        row.setLayoutParams(rowParams);
                        TextView name = new TextView(this);
                        String display = names != null && names.get(username) != null
                                ? String.valueOf(names.get(username)) : username;
                        name.setText(username.equals(currentUsernameLower) ? display + " (you)" : display);
                        name.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.app_text));
                        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                        firestore.collection("profiles").document(username).get().addOnSuccessListener(profile -> {
                            String latest = profile.getString("displayName");
                            if (!TextUtils.isEmpty(latest)) {
                                name.setText(username.equals(currentUsernameLower) ? latest + " (you)" : latest);
                            }
                        });
                        row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        if (creator && !username.equals(currentUsernameLower)) {
                            Button remove = new com.google.android.material.button.MaterialButton(this);
                            remove.setText("Remove");
                            remove.setAllCaps(false);
                            remove.setOnClickListener(v -> new AlertDialog.Builder(this)
                                    .setMessage("Remove " + name.getText() + " from the group?")
                                    .setNegativeButton("Cancel", null)
                                    .setPositiveButton("Remove", (dialog, which) -> removeGroupMember(username, false))
                                    .show());
                            row.addView(remove);
                        }
                        membersContainer.addView(row);
                    }
                })
                .addOnFailureListener(error -> status.setText("Could not load group: " + error.getMessage()));
    }

    private void bindGroupPhotos(String groupId, FrameLayout avatar, ImageView image, TextView fallback) {
        FrameLayout header = findViewById(R.id.pageHeader);
        DocumentReference group = firestore.collection("conversations").document(groupId);
        List<ProfilePhotoViewer.Photo> uploaded = new ArrayList<>();
        String[] primary = {null};
        boolean[] loading = {true};
        boolean[] failed = {false};
        ProfilePhotoViewer viewer = new ProfilePhotoViewer(this, header, avatar, true,
                new ProfilePhotoViewer.Actions() {
                    @Override public void load(ImageView target, String url, java.util.function.Consumer<Boolean> done) {
                        loadViewerPhoto(target, url, done);
                    }
                    @Override public void save(ProfilePhotoViewer.Photo photo) { savePhoto(photo.url); }
                    @Override public void select(ProfilePhotoViewer.Photo photo) {
                        group.update("photoUrl", photo.url, "updatedAt", FieldValue.serverTimestamp());
                    }
                    @Override public void delete(ProfilePhotoViewer.Photo photo) {
                        new AlertDialog.Builder(MainActivity.this).setTitle("Delete group photo?")
                                .setMessage("This removes the photo from the group.")
                                .setNegativeButton("Cancel", null).setPositiveButton("Delete", (d, w) -> {
                                    deleteGroupPhoto(group, photo.url);
                                }).show();
                    }
                });
        activePhotoViewer = viewer;
        presenceListeners.add(group.addSnapshotListener((doc, error) -> {
            if (activePhotoViewer != viewer) return;
            if (error == null && doc != null && doc.exists()) {
                primary[0] = doc.getString("photoUrl");
                if (!TextUtils.isEmpty(primary[0])) setProfileImage(image, fallback, primary[0]);
                else { image.setTag(null); image.setImageDrawable(null); fallback.setVisibility(View.VISIBLE); }
            }
            viewer.update(primary[0], uploaded, loading[0], failed[0]);
        }));
        presenceListeners.add(group.collection("photos").orderBy("createdAt", Query.Direction.DESCENDING)
                .addSnapshotListener((snapshot, error) -> {
                    if (activePhotoViewer != viewer) return;
                    loading[0] = false;
                    failed[0] = error != null;
                    if (snapshot != null && error == null) {
                        uploaded.clear();
                        for (DocumentSnapshot photo : snapshot.getDocuments()) {
                            String url = photo.getString("url");
                            if (!TextUtils.isEmpty(url)) uploaded.add(new ProfilePhotoViewer.Photo(photo.getId(), url));
                        }
                    }
                    viewer.update(primary[0], uploaded, loading[0], failed[0]);
                }));
    }

    private void deleteGroupPhoto(DocumentReference group, String url) {
        group.collection("photos").orderBy("createdAt", Query.Direction.DESCENDING).get()
                .addOnSuccessListener(photos -> {
                    String next = null;
                    List<DocumentReference> removed = new ArrayList<>();
                    for (DocumentSnapshot photo : photos.getDocuments()) {
                        String candidate = photo.getString("url");
                        if (TextUtils.equals(url, candidate)) removed.add(photo.getReference());
                        else if (next == null && !TextUtils.isEmpty(candidate)) next = candidate;
                    }
                    String replacement = next;
                    firestore.runTransaction(tx -> {
                        DocumentSnapshot current = tx.get(group);
                        if (!current.exists()) throw new IllegalStateException("Group unavailable");
                        for (DocumentReference ref : removed) tx.delete(ref);
                        if (TextUtils.equals(url, current.getString("photoUrl"))) {
                            tx.update(group, "photoUrl", replacement != null ? replacement : FieldValue.delete(),
                                    "updatedAt", FieldValue.serverTimestamp());
                        }
                        return null;
                    }).addOnSuccessListener(unused -> Toast.makeText(this, "Group photo removed.", Toast.LENGTH_SHORT).show())
                            .addOnFailureListener(error -> Toast.makeText(this,
                                    "Could not delete photo: " + error.getMessage(), Toast.LENGTH_SHORT).show());
                }).addOnFailureListener(error -> Toast.makeText(this,
                        "Could not load group photos: " + error.getMessage(), Toast.LENGTH_SHORT).show());
    }

    @SuppressWarnings("unchecked")
    private void removeGroupMember(String usernameLower, boolean leaving) {
        DocumentReference groupRef = firestore.collection("conversations").document(activeConversationId);
        groupRef.get().addOnSuccessListener(group -> {
            if (!group.exists()) {
                showChats();
                return;
            }
            if ((!leaving && !isGroupCreator(group)) || (leaving && !currentUsernameLower.equals(usernameLower))
                    || (leaving && isGroupCreator(group))) return;
            List<String> members = (List<String>) group.get("participants");
            List<String> updatedMembers = members == null ? new ArrayList<>() : new ArrayList<>(members);
            updatedMembers.remove(usernameLower);
            Map<String, Object> names = (Map<String, Object>) group.get("participantNames");
            Map<String, Object> updatedNames = names == null ? new HashMap<>() : new HashMap<>(names);
            updatedNames.remove(usernameLower);
            if (updatedMembers.isEmpty()) return;
            groupRef.update("participants", updatedMembers, "participantNames", updatedNames,
                            "updatedAt", FieldValue.serverTimestamp())
                    .addOnSuccessListener(unused -> {
                        if (leaving) showChats();
                        else if (currentScreen.equals("group_management")) {
                            EditText titleInput = findViewById(R.id.groupTitleInput);
                            LinearLayout container = findViewById(R.id.groupMembersContainer);
                            TextView status = findViewById(R.id.groupManagementStatus);
                            status.setText("Member removed.");
                            refreshGroupManagement(titleInput, container, status);
                        }
                    });
        });
    }

    private boolean isGroupCreator(DocumentSnapshot group) {
        String creator = group.getString("creatorUsernameLower");
        if (TextUtils.isEmpty(creator)) {
            Object participants = group.get("participants");
            if (participants instanceof List && !((List<?>) participants).isEmpty()) {
                creator = String.valueOf(((List<?>) participants).get(0));
            }
        }
        return currentUsernameLower.equals(creator);
    }

    private void deleteGroupAsCreator() {
        if (TextUtils.isEmpty(activeConversationId)) return;
        String groupId = activeConversationId;
        firestore.collection("conversations").document(groupId).get().addOnSuccessListener(group -> {
            if (group.exists() && isGroupCreator(group)) deleteGroupContents(groupId, "messages");
        });
    }

    private void deleteGroupContents(String groupId, String collection) {
        DocumentReference group = firestore.collection("conversations").document(groupId);
        group.collection(collection).limit(400).get().addOnSuccessListener(snapshot -> {
            if (snapshot.isEmpty()) {
                if (collection.equals("messages")) deleteGroupContents(groupId, "photos");
                else deleteGroupConversationDocument(groupId);
                return;
            }
            WriteBatch batch = firestore.batch();
            for (DocumentSnapshot item : snapshot.getDocuments()) batch.delete(item.getReference());
            batch.commit().addOnSuccessListener(unused -> deleteGroupContents(groupId, collection))
                    .addOnFailureListener(error -> showPhotoUploadResult("Could not finish deleting group."));
        }).addOnFailureListener(error -> showPhotoUploadResult("Could not finish deleting group."));
    }

    private void deleteGroupConversationDocument(String groupId) {
        firestore.collection("conversations").document(groupId).delete()
                .addOnSuccessListener(unused -> {
                    if (!groupId.equals(activeConversationId)) return;
                    activeConversationId = null;
                    activeConversationOtherUsernameLower = null;
                    showChats();
                });
    }

    // ---------------- NEW CONVERSATION ----------------

    private void showNewConversation() {
        clearListeners();
        currentScreen = "new_conversation";
        setContentView(R.layout.activity_new_conversation);
        installSystemBarInsets();

        RadioGroup conversationTypeGroup = findViewById(R.id.conversationTypeGroup);
        EditText groupNameInput = findViewById(R.id.groupNameInput);
        LinearLayout selectableContainer = findViewById(R.id.selectableContactsContainer);
        TextView loadingText = findViewById(R.id.loadingSelectableContactsText);
        Button startButton = findViewById(R.id.startConversationButton);
        Button cancelButton = findViewById(R.id.cancelConversationButton);
        TextView selectionError = findViewById(R.id.selectionError);

        conversationTypeGroup.setOnCheckedChangeListener((group, checkedId) ->
                groupNameInput.setVisibility(
                        checkedId == R.id.groupChatOption ? View.VISIBLE : View.GONE
                ));

        List<CheckBox> contactCheckBoxes = new ArrayList<>();
        List<ContactEntry> contactEntries = new ArrayList<>();

        EditText usernameInput = findViewById(R.id.usernameSearchInput);
        Button searchUserButton = findViewById(R.id.searchUserButton);
        searchUserButton.setOnClickListener(v -> {
            String enteredUsername = usernameInput.getText().toString().trim();
            if (enteredUsername.startsWith("@")) enteredUsername = enteredUsername.substring(1);
            if (enteredUsername.isEmpty()) {
                usernameInput.setError("Enter a username");
                return;
            }
            final String username = enteredUsername;
            String key = username.toLowerCase(Locale.ROOT);
            loadingText.setText("Searching...");
            findProfileByUsername(key)
                    .addOnSuccessListener(doc -> {
                        if (!currentScreen.equals("new_conversation")) return;
                        ContactEntry entry = contactFromProfile(doc);
                        if (entry == null) {
                            loadingText.setText("No account found for @" + username + ".");
                            return;
                        }
                        for (ContactEntry existing : contactEntries) {
                            if (existing.usernameLower.equals(entry.usernameLower)) {
                                loadingText.setText("@" + entry.username + " is already selected.");
                                return;
                            }
                        }
                        CheckBox checkBox = new CheckBox(this);
                        checkBox.setText(entry.displayName + " (@" + entry.username + ")");
                        checkBox.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.app_text));
                        checkBox.setButtonTintList(android.content.res.ColorStateList.valueOf(0xFF2466B3));
                        selectableContainer.addView(checkBox);
                        contactCheckBoxes.add(checkBox);
                        contactEntries.add(entry);
                        loadingText.setText("Found @" + entry.username + ". Search again to add more people.");
                    })
                    .addOnFailureListener(e -> loadingText.setText("Search failed: " + e.getMessage()));
        });

        startButton.setOnClickListener(v -> {
            selectionError.setText("");
            List<ContactEntry> selected = new ArrayList<>();
            for (int i = 0; i < contactCheckBoxes.size(); i++) {
                if (contactCheckBoxes.get(i).isChecked()) {
                    selected.add(contactEntries.get(i));
                }
            }

            boolean isGroup = conversationTypeGroup.getCheckedRadioButtonId() == R.id.groupChatOption;

            if (!isGroup && selected.size() != 1) {
                selectionError.setText("Select exactly one contact for a private conversation.");
                return;
            }

            startButton.setEnabled(false);

            if (!isGroup) {
                openOrCreatePrivateConversation(selected.get(0));
            } else {
                String customGroupName = groupNameInput.getText().toString().trim();
                createGroupConversation(customGroupName, selected, startButton, selectionError);
            }
        });

        cancelButton.setOnClickListener(v -> showChats());
    }

    private void uploadProfilePhoto(Uri uri) {
        if (!SessionManager.isLoggedIn(this) || TextUtils.isEmpty(currentUsernameLower)) {
            Toast.makeText(this, "Open your profile after signing in to add photos.", Toast.LENGTH_SHORT).show();
            return;
        }
        String photoId = UUID.randomUUID().toString();
        String username = currentUsernameLower;
        android.content.ContentResolver resolver = getApplicationContext().getContentResolver();
        PHOTO_UPLOADS.execute(() -> {
            try {
                org.json.JSONObject result = CloudinaryPhotos.upload(resolver, uri);
                String url = result.getString("secure_url");
                DocumentReference profileRef = firestore.collection("profiles").document(username);
                Map<String, Object> photo = new HashMap<>();
                photo.put("url", url);
                photo.put("publicId", result.optString("public_id"));
                photo.put("createdAt", FieldValue.serverTimestamp());
                profileRef.collection("photos").document(photoId).set(photo)
                        .continueWithTask(task -> {
                            if (!task.isSuccessful()) throw task.getException();
                            return firestore.runTransaction(transaction -> {
                                DocumentSnapshot profile = transaction.get(profileRef);
                                if (TextUtils.isEmpty(getProfilePhotoValue(profile))) {
                                    transaction.set(profileRef, Collections.singletonMap("photoUrl", url), SetOptions.merge());
                                }
                                return null;
                            });
                        })
                        .addOnSuccessListener(unused -> showPhotoUploadResult("Photo added to your profile."))
                        .addOnFailureListener(error -> showPhotoUploadResult("Could not save photo: " + error.getMessage()));
            } catch (Exception error) {
                showPhotoUploadResult("Could not upload photo: " + error.getMessage());
            }
        });
    }

    private void showPhotoUploadResult(String message) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) {
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void setPrimaryProfilePhoto(String url, ImageView target, TextView fallback) {
        firestore.collection("profiles").document(currentUsernameLower)
                .set(Collections.singletonMap("photoUrl", url), SetOptions.merge())
                .addOnSuccessListener(unused -> {
                    if (target != null && fallback != null && currentScreen.equals("profile")) {
                        setProfileImage(target, fallback, url);
                    }
                })
                .addOnFailureListener(error -> Toast.makeText(this,
                        "Could not select profile photo: " + error.getMessage(), Toast.LENGTH_SHORT).show());
    }

    private void setProfileImage(ImageView image, TextView fallback, String photoValue) {
        loadPhotoInto(image, photoValue, () -> {
            image.setVisibility(View.VISIBLE);
            fallback.setVisibility(View.GONE);
        });
    }


    private void loadPhotoInto(ImageView image, String photoValue, Runnable onLoaded) {
        if (TextUtils.isEmpty(photoValue)) return;
        if (photoValue.equals(image.getTag())) return;
        image.setTag(photoValue);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (photoValue.startsWith("https://")) {
            PHOTO_DOWNLOADS.execute(() -> {
                try {
                    Bitmap bitmap = decodePhotoBitmap(CloudinaryPhotos.download(photoValue));
                    runOnUiThread(() -> {
                        if (isDestroyed() || !photoValue.equals(image.getTag())) return;
                        if (bitmap != null) {
                            image.setImageBitmap(bitmap);
                            if (onLoaded != null) onLoaded.run();
                        } else {
                            image.setTag(null);
                        }
                    });
                } catch (Exception ignored) {
                    runOnUiThread(() -> {
                        if (photoValue.equals(image.getTag())) image.setTag(null);
                    });
                }
            });
            return;
        }
        if (photoValue.startsWith("gs://")) {
            try {
                FirebaseStorage.getInstance().getReferenceFromUrl(photoValue)
                        .getBytes(20L * 1024L * 1024L)
                        .addOnSuccessListener(bytes -> {
                            if (!photoValue.equals(image.getTag())) return;
                            Bitmap bitmap = decodePhotoBitmap(bytes);
                            if (bitmap != null) {
                                image.setImageBitmap(bitmap);
                                if (onLoaded != null) onLoaded.run();
                            }
                        });
            } catch (IllegalArgumentException ignored) { }
            return;
        }
        try {
            byte[] bytes = android.util.Base64.decode(photoValue, android.util.Base64.DEFAULT);
            Bitmap bitmap = decodePhotoBitmap(bytes);
            if (bitmap != null) {
                image.setImageBitmap(bitmap);
                if (onLoaded != null) onLoaded.run();
            }
        } catch (IllegalArgumentException ignored) { }
    }

    private String getProfilePhotoValue(DocumentSnapshot profile) {
        String url = profile.getString("photoUrl");
        return !TextUtils.isEmpty(url) ? url : profile.getString("photoBase64");
    }

    private Bitmap decodePhotoBitmap(byte[] bytes) {
        return decodePhotoBitmap(bytes, 512);
    }

    private Bitmap decodePhotoBitmap(byte[] bytes, int maxDimension) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / options.inSampleSize > maxDimension) {
            options.inSampleSize *= 2;
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    }

    private void openOrCreatePrivateConversation(ContactEntry other) {
        String first = currentUsernameLower.compareTo(other.usernameLower) <= 0
                ? currentUsernameLower
                : other.usernameLower;
        String second = currentUsernameLower.compareTo(other.usernameLower) <= 0
                ? other.usernameLower
                : currentUsernameLower;
        String conversationId = "private_" + first + "__" + second;

        String myDisplayName = preferences.getString("name", currentUsername);
        if (TextUtils.isEmpty(myDisplayName)) {
            myDisplayName = currentUsername;
        }

        DocumentReference convoRef = firestore.collection("conversations").document(conversationId);
        final String finalMyDisplayName = myDisplayName;

        convoRef.get()
                .addOnSuccessListener(doc -> {
                    if (doc.exists()) {
                        activeConversationId = conversationId;
                        activeConversationTitle = other.displayName;
                        activeConversationSubtitle = "Private conversation";
                        activeConversationIsGroup = false;
                        activeConversationOtherUsernameLower = other.usernameLower;
                        showConversation();
                        return;
                    }

                    Map<String, Object> participantNames = new HashMap<>();
                    participantNames.put(currentUsernameLower, finalMyDisplayName);
                    participantNames.put(other.usernameLower, other.displayName);

                    Map<String, Object> convoData = new HashMap<>();
                    convoData.put("type", "private");
                    convoData.put("title", other.displayName);
                    convoData.put("participants", Arrays.asList(first, second));
                    convoData.put("participantNames", participantNames);
                    convoData.put("lastMessage", "");
                    convoData.put("lastMessageSender", "");
                    convoData.put("lastMessageAt", FieldValue.serverTimestamp());
                    convoData.put("createdAt", FieldValue.serverTimestamp());

                    convoRef.set(convoData)
                            .addOnSuccessListener(unused -> {
                                activeConversationId = conversationId;
                                activeConversationTitle = other.displayName;
                                activeConversationSubtitle = "Private conversation";
                                activeConversationIsGroup = false;
                                activeConversationOtherUsernameLower = other.usernameLower;
                                showConversation();
                            })
                            .addOnFailureListener(e -> Toast.makeText(
                                    this,
                                    "Could not create chat: " + e.getMessage(),
                                    Toast.LENGTH_SHORT
                            ).show());
                })
                .addOnFailureListener(e -> Toast.makeText(
                        this,
                        "Could not open chat: " + e.getMessage(),
                        Toast.LENGTH_SHORT
                ).show());
    }

    private void createGroupConversation(
            String customGroupName,
            List<ContactEntry> selected,
            Button startButton,
            TextView errorText
    ) {
        String myDisplayName = preferences.getString("name", currentUsername);
        if (TextUtils.isEmpty(myDisplayName)) {
            myDisplayName = currentUsername;
        }

        List<String> participants = new ArrayList<>();
        Map<String, Object> participantNames = new HashMap<>();
        List<String> selectedNames = new ArrayList<>();

        participants.add(currentUsernameLower);
        participantNames.put(currentUsernameLower, myDisplayName);

        for (ContactEntry entry : selected) {
            participants.add(entry.usernameLower);
            participantNames.put(entry.usernameLower, entry.displayName);
            selectedNames.add(entry.displayName);
        }

        String requestedGroupTitle = !TextUtils.isEmpty(customGroupName)
                ? customGroupName
                : String.join(", ", selectedNames);
        final String groupTitle = TextUtils.isEmpty(requestedGroupTitle) ? "My group" : requestedGroupTitle;

        DocumentReference convoRef = firestore.collection("conversations").document();

        Map<String, Object> convoData = new HashMap<>();
        convoData.put("type", "group");
        convoData.put("creatorUsernameLower", currentUsernameLower);
        convoData.put("title", groupTitle);
        convoData.put("participants", participants);
        convoData.put("participantNames", participantNames);
        convoData.put("lastMessage", "");
        convoData.put("lastMessageSender", "");
        convoData.put("lastMessageAt", FieldValue.serverTimestamp());
        convoData.put("createdAt", FieldValue.serverTimestamp());

        convoRef.set(convoData)
                .addOnSuccessListener(unused -> {
                    activeConversationId = convoRef.getId();
                    activeConversationTitle = groupTitle;
                    activeConversationSubtitle = participants.size() + " members";
                    activeConversationIsGroup = true;
                    activeConversationOtherUsernameLower = null;
                    showConversation();
                })
                .addOnFailureListener(e -> {
                    startButton.setEnabled(true);
                    errorText.setText("Could not create group: " + e.getMessage());
                });
    }

    // ---------------- CONVERSATION SCREEN ----------------

    private void showConversation() {
        clearListeners();
        currentScreen = "conversation";
        setContentView(R.layout.activity_conversation);
        installSystemBarInsets();

        TextView title = findViewById(R.id.conversationTitle);
        TextView subtitle = findViewById(R.id.conversationSubtitle);
        FrameLayout avatarHost = findViewById(R.id.conversationAvatarHost);
        TextView backButton = findViewById(R.id.backToChatsButton);
        EditText messageInput = findViewById(R.id.messageInput);
        Button sendButton = findViewById(R.id.sendMessageButton);
        LinearLayout messagesContainer = findViewById(R.id.messagesContainer);
        TextView emptyMessagesText = findViewById(R.id.emptyMessagesText);
        ScrollView messageScrollView = findViewById(R.id.messageScrollView);

        title.setText(activeConversationTitle);
        subtitle.setText(activeConversationSubtitle);
        backButton.setOnClickListener(v -> showChats());

        AvatarBadge conversationAvatar = new AvatarBadge(activeConversationTitle, null,
                false, activeConversationIsGroup, 42, 13);
        avatarHost.addView(conversationAvatar.root,
                new FrameLayout.LayoutParams(dp(42), dp(42)));
        if (activeConversationIsGroup) {
            avatarHost.setClickable(true);
            avatarHost.setFocusable(true);
            avatarHost.setOnClickListener(v -> showGroupManagement());
            presenceListeners.add(firestore.collection("conversations").document(activeConversationId)
                    .addSnapshotListener((group, error) -> {
                        if (error == null && group != null && group.exists()) {
                            conversationAvatar.setPhoto(group.getString("photoUrl"));
                        }
                    }));
        } else {
            avatarHost.setOnClickListener(v -> showOtherProfile(activeConversationOtherUsernameLower));
        }
        if (!activeConversationIsGroup && !TextUtils.isEmpty(activeConversationOtherUsernameLower)) {
            final String otherUsername = activeConversationOtherUsernameLower;
            PresenceBinding binding = new PresenceBinding(conversationAvatar, subtitle, false);
            activePresenceBindings.add(binding);
            ListenerRegistration presenceListener = firestore.collection("profiles")
                    .document(otherUsername)
                    .addSnapshotListener((profile, error) -> {
                        if (error != null || profile == null || !profile.exists()) return;
                        conversationAvatar.setPhoto(getProfilePhotoValue(profile));
                        String display = profile.getString("displayName");
                        if (!TextUtils.isEmpty(display)) title.setText(display);
                        binding.updatePresence(profile);
                    });
            presenceListeners.add(presenceListener);
        }

        if (TextUtils.isEmpty(activeConversationId)) {
            emptyMessagesText.setText("No conversation selected.");
            return;
        }

        DocumentReference convoRef = firestore.collection("conversations").document(activeConversationId);
        findViewById(R.id.sendPhotoButton).setOnClickListener(v -> pickConversationPhoto(false));
        final boolean[] firstSnapshot = {true};
        final String[] lastVisibleMessage = {null};
        messageScrollView.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (oldBottom > oldTop && bottom - top < oldBottom - oldTop
                    && messageScrollView.getScrollY() + oldBottom - oldTop >= messagesContainer.getHeight() - dp(80)) {
                scrollConversationToEnd(messageScrollView, messagesContainer);
            }
        });

        messagesListener = convoRef.collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .addSnapshotListener((snapshots, error) -> {
                    if (error != null) {
                        emptyMessagesText.setVisibility(View.VISIBLE);
                        emptyMessagesText.setText("Could not load messages: " + error.getMessage());
                        return;
                    }

                    boolean nearBottom = firstSnapshot[0] || messageScrollView.getScrollY()
                            + messageScrollView.getHeight() >= messagesContainer.getHeight() - dp(80);
                    firstSnapshot[0] = false;
                    messagesContainer.removeAllViews();

                    if (snapshots == null || snapshots.isEmpty()) {
                        emptyMessagesText.setText("No messages yet. Say hello!");
                        emptyMessagesText.setVisibility(View.VISIBLE);
                        messagesContainer.addView(emptyMessagesText);
                        return;
                    }

                    DocumentSnapshot lastVisible = null;
                    for (DocumentSnapshot doc : snapshots.getDocuments()) {
                        Object hiddenFor = doc.get("hiddenFor");
                        if (hiddenFor instanceof List && ((List<?>) hiddenFor).contains(currentUsernameLower)) continue;
                        messagesContainer.addView(buildMessageBubble(doc));
                        lastVisible = doc;
                    }
                    boolean ownNewMessage = lastVisible != null && !lastVisible.getId().equals(lastVisibleMessage[0])
                            && currentUsernameLower.equals(lastVisible.getString("senderUsernameLower"));
                    lastVisibleMessage[0] = lastVisible == null ? null : lastVisible.getId();
                    if (nearBottom || ownNewMessage) scrollConversationToEnd(messageScrollView, messagesContainer);
                });

        sendButton.setOnClickListener(v -> {
            String text = messageInput.getText().toString().trim();
            if (text.isEmpty()) {
                return;
            }

            sendButton.setEnabled(false);
            messageInput.setText("");

            DocumentReference messageRef = convoRef.collection("messages").document();

            Map<String, Object> messageData = new HashMap<>();
            messageData.put("senderUsername", currentUsername);
            messageData.put("senderUsernameLower", currentUsernameLower);
            messageData.put("text", text);
            messageData.put("createdAt", FieldValue.serverTimestamp());

            Map<String, Object> convoUpdate = new HashMap<>();
            convoUpdate.put("lastMessage", text);
            convoUpdate.put("lastMessageId", messageRef.getId());
            convoUpdate.put("hiddenLastFor", FieldValue.delete());
            convoUpdate.put("lastMessageSender", currentUsername);
            convoUpdate.put("lastMessageAt", FieldValue.serverTimestamp());

            WriteBatch batch = firestore.batch();
            batch.set(messageRef, messageData);
            batch.update(convoRef, convoUpdate);

            batch.commit()
                    .addOnSuccessListener(unused -> sendButton.setEnabled(true))
                    .addOnFailureListener(e -> {
                        sendButton.setEnabled(true);
                        messageInput.setText(text);
                        Toast.makeText(
                                this,
                                "Failed to send message: " + e.getMessage(),
                                Toast.LENGTH_SHORT
                        ).show();
                    });
        });
    }

    private void scrollConversationToEnd(ScrollView scroll, LinearLayout messages) {
        android.view.ViewTreeObserver observer = messages.getViewTreeObserver();
        observer.addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
            @Override public void onGlobalLayout() {
                if (messages.getViewTreeObserver().isAlive()) {
                    messages.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                }
                scroll.scrollTo(0, Math.max(0, messages.getHeight() - scroll.getHeight()));
            }
        });
        messages.requestLayout();
    }

    private View buildMessageBubble(DocumentSnapshot doc) {
        String text = doc.getString("text");
        String photoUrl = doc.getString("photoUrl");
        boolean deleted = Boolean.TRUE.equals(doc.getBoolean("deleted"));
        String senderLower = doc.getString("senderUsernameLower");
        String senderName = doc.getString("senderUsername");
        boolean isOutgoing = currentUsernameLower.equals(senderLower);
        String timeText = formatTimestamp(doc.getTimestamp("createdAt"));

        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams wrapperParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        wrapper.setGravity(isOutgoing ? Gravity.END : Gravity.START);
        wrapperParams.bottomMargin = dp(10);
        wrapper.setLayoutParams(wrapperParams);

        LinearLayout bubble = new LinearLayout(this);
        bubble.setOrientation(LinearLayout.VERTICAL);
        int maxBubbleWidth = Math.min(dp(360), (int) (getResources().getDisplayMetrics().widthPixels * 0.82f));
        bubble.setPadding(dp(14), dp(9), dp(14), dp(9));
        bubble.setBackgroundResource(isOutgoing
                ? R.drawable.bg_message_bubble
                : R.drawable.bg_message_bubble_incoming);

        if (!isOutgoing && activeConversationIsGroup && !TextUtils.isEmpty(senderName)) {
            TextView senderView = new TextView(this);
            senderView.setText(senderName);
            senderView.setTextColor(ContextCompat.getColor(this, R.color.theme_link));
            senderView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            senderView.setTypeface(null, Typeface.BOLD);
            bubble.addView(senderView);
        }

        if (!deleted && !TextUtils.isEmpty(photoUrl)) {
            ImageView photo = new ImageView(this);
            photo.setContentDescription("Open message photo");
            bubble.addView(photo, new LinearLayout.LayoutParams(Math.min(maxBubbleWidth - dp(28), dp(240)), dp(180)));
            loadPhotoInto(photo, photoUrl, null);
            photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            photo.setOnClickListener(v -> showMessagePhoto(photoUrl));
            photo.setOnLongClickListener(v -> {
                showMessageOptions(doc, isOutgoing, false, text, photoUrl);
                return true;
            });
        }
        TextView textView = new TextView(this);
        textView.setText(deleted ? "This message was deleted" : text != null ? text : "");
        textView.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.app_text));
        textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        textView.setMaxWidth(maxBubbleWidth - dp(28));
        textView.setHorizontallyScrolling(false);
        textView.setMaxLines(Integer.MAX_VALUE);
        textView.setEllipsize(null);
        if (deleted) textView.setTypeface(null, Typeface.ITALIC);
        if (deleted || !TextUtils.isEmpty(text) || TextUtils.isEmpty(photoUrl)) {
            bubble.addView(textView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        if (!deleted && Boolean.TRUE.equals(doc.getBoolean("forwarded"))) {
            TextView forwarded = new TextView(this);
            forwarded.setText("Forwarded");
            forwarded.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            forwarded.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.app_muted));
            bubble.addView(forwarded, 0);
        }

        if (!TextUtils.isEmpty(timeText)) {
            TextView timeView = new TextView(this);
            timeView.setText(!deleted && doc.get("editedAt") != null ? "Edited · " + timeText : timeText);
            timeView.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.app_muted));
            timeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            timeParams.gravity = Gravity.END;
            timeParams.topMargin = dp(3);
            timeView.setLayoutParams(timeParams);
            bubble.addView(timeView);
        }

        wrapper.addView(bubble, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bubble.setOnLongClickListener(v -> {
            showMessageOptions(doc, isOutgoing, deleted, text, photoUrl);
            return true;
        });
        return wrapper;
    }

    private void showMessagePhoto(String url) {
        android.app.Dialog dialog = new android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar);
        FrameLayout screen = new FrameLayout(this);
        screen.setBackgroundColor(0xFF102746);
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        screen.addView(image, new FrameLayout.LayoutParams(-1, -1));
        android.widget.ProgressBar loading = new android.widget.ProgressBar(this);
        screen.addView(loading, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));
        TextView error = new TextView(this);
        error.setText("Photo unavailable");
        error.setTextColor(0xFFFFFFFF);
        error.setVisibility(View.GONE);
        screen.addView(error, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setBackgroundColor(0xBB123D73);
        TextView close = photoViewerButton("‹  Close");
        close.setOnClickListener(v -> dialog.dismiss());
        toolbar.addView(close, new LinearLayout.LayoutParams(-2, dp(44)));
        toolbar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        TextView save = photoViewerButton("Save");
        save.setOnClickListener(v -> savePhoto(url));
        toolbar.addView(save, new LinearLayout.LayoutParams(-2, dp(44)));
        screen.addView(toolbar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        dialog.setContentView(screen);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(-1, -1);
            dialog.getWindow().setStatusBarColor(0xFF123D73);
            dialog.getWindow().setNavigationBarColor(0xFF102746);
        }
        loadViewerPhoto(image, url, success -> {
            loading.setVisibility(View.GONE);
            if (!success) error.setVisibility(View.VISIBLE);
        });
    }

    private TextView photoViewerButton(String label) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setTextColor(ContextCompat.getColor(this, R.color.button_blue));
        button.setBackgroundResource(R.drawable.bg_button_white);
        button.setTextSize(16);
        button.setGravity(Gravity.CENTER_VERTICAL);
        button.setPadding(dp(16), 0, dp(16), 0);
        return button;
    }

    private void fetchPhotoBytes(String url, java.util.function.Consumer<byte[]> callback) {
        if (url.startsWith("gs://")) {
            try {
                FirebaseStorage.getInstance().getReferenceFromUrl(url).getBytes(20L * 1024 * 1024)
                        .addOnSuccessListener(callback::accept).addOnFailureListener(error -> callback.accept(null));
            } catch (IllegalArgumentException error) { callback.accept(null); }
            return;
        }
        PHOTO_DOWNLOADS.execute(() -> {
            byte[] bytes = null;
            try {
                bytes = url.startsWith("https://") ? CloudinaryPhotos.download(url)
                        : android.util.Base64.decode(url, android.util.Base64.DEFAULT);
            } catch (Exception ignored) { }
            byte[] result = bytes;
            runOnUiThread(() -> callback.accept(result));
        });
    }

    private void savePhoto(String url) {
        if (TextUtils.isEmpty(url)) return;
        Toast.makeText(this, "Preparing photo…", Toast.LENGTH_SHORT).show();
        fetchPhotoBytes(url, bytes -> {
            if (isFinishing() || isDestroyed()) return;
            if (bytes == null) { Toast.makeText(this, "Photo unavailable.", Toast.LENGTH_SHORT).show(); return; }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            String mime = options.outMimeType != null ? options.outMimeType : "image/jpeg";
            String extension = "image/png".equals(mime) ? ".png" : "image/webp".equals(mime) ? ".webp"
                    : "image/gif".equals(mime) ? ".gif" : ".jpg";
            pendingSavePhotoUrl = url;
            pendingSavePhotoBytes = bytes;
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(mime).putExtra(Intent.EXTRA_TITLE, "ChatApp-photo" + extension);
            try { savePhotoPicker.launch(intent); }
            catch (Exception error) { pendingSavePhotoUrl = null; pendingSavePhotoBytes = null;
                Toast.makeText(this, "Could not open the file picker.", Toast.LENGTH_SHORT).show(); }
        });
    }

    private void writePhotoToDevice(String url, Uri destination) {
        byte[] cached = pendingSavePhotoBytes;
        pendingSavePhotoBytes = null;
        java.util.function.Consumer<byte[]> write = bytes -> {
            if (bytes == null) { showPhotoUploadResult("Photo unavailable."); return; }
            PHOTO_DOWNLOADS.execute(() -> {
                try (java.io.OutputStream out = getContentResolver().openOutputStream(destination)) {
                    if (out == null) throw new java.io.IOException("Cannot open file");
                    out.write(bytes);
                    showPhotoUploadResult("Photo saved.");
                } catch (Exception error) { showPhotoUploadResult("Could not save photo."); }
            });
        };
        if (cached != null) write.accept(cached); else fetchPhotoBytes(url, write);
    }

    private void showMessageOptions(DocumentSnapshot message, boolean own, boolean deleted, String text, String photoUrl) {
        List<String> options = new ArrayList<>();
        if (!deleted && own && !TextUtils.isEmpty(text)) options.add("Edit");
        if (!deleted && (!TextUtils.isEmpty(text) || !TextUtils.isEmpty(photoUrl))) options.add("Forward");
        if (!deleted && !TextUtils.isEmpty(photoUrl)) options.add("Save photo");
        options.add("Delete for me");
        if (!deleted && own) options.add("Delete for all");
        com.google.android.material.bottomsheet.BottomSheetDialog sheet =
                new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setPadding(dp(16), dp(12), dp(16), dp(24));
        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable();
        background.setColor(ContextCompat.getColor(this, R.color.app_background));
        float radius = dp(24);
        background.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
        menu.setBackground(background);
        View handle = new View(this);
        android.graphics.drawable.GradientDrawable handleBackground = new android.graphics.drawable.GradientDrawable();
        handleBackground.setColor(ContextCompat.getColor(this, R.color.theme_primary));
        handleBackground.setCornerRadius(dp(4));
        handle.setBackground(handleBackground);
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(dp(36), dp(4));
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        handleParams.bottomMargin = dp(12);
        menu.addView(handle, handleParams);
        for (String option : options) {
            TextView row = new TextView(this);
            row.setText(option);
            row.setTextSize(16);
            row.setTextColor(ContextCompat.getColor(this, R.color.button_blue));
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), 0, dp(16), 0);
            row.setBackgroundResource(R.drawable.bg_button_white);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, dp(48));
            rowParams.topMargin = dp(4);
            menu.addView(row, rowParams);
            row.setOnClickListener(v -> {
                sheet.dismiss();
                switch (option) {
                        case "Edit": editMessage(message, text); break;
                        case "Forward": showForwardDialog(text, photoUrl); break;
                        case "Save photo": savePhoto(photoUrl); break;
                        case "Delete for me": confirmMessageDeletion(message, false); break;
                        case "Delete for all": confirmMessageDeletion(message, true); break;
                }
            });
        }
        sheet.setContentView(menu);
        sheet.show();
    }

    private void editMessage(DocumentSnapshot message, String text) {
        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMinLines(3);
        input.setMaxLines(8);
        input.setText(text);
        input.setSelection(input.length());
        FrameLayout container = new FrameLayout(this);
        container.setPadding(dp(20), dp(8), dp(20), 0);
        container.addView(input);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Edit message").setView(container)
                .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String replacement = input.getText().toString().trim();
            if (replacement.isEmpty()) {
                input.setError("Enter a message");
                return;
            }
            mutateMessage(message, replacement, false, false);
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void confirmMessageDeletion(DocumentSnapshot message, boolean forAll) {
        new AlertDialog.Builder(this)
                .setTitle(forAll ? "Delete for all?" : "Delete for me?")
                .setMessage(forAll ? "This message will be removed for everyone." : "This message will be hidden from your chat.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> mutateMessage(message, null, forAll, !forAll))
                .show();
    }

    private void mutateMessage(DocumentSnapshot message, String replacement, boolean deleteAll, boolean hide) {
        DocumentReference messageRef = message.getReference();
        DocumentReference conversationRef = messageRef.getParent().getParent();
        if (conversationRef == null) return;
        firestore.runTransaction(transaction -> {
            DocumentSnapshot current = transaction.get(messageRef);
            DocumentSnapshot conversation = transaction.get(conversationRef);
            if (!current.exists() || !conversation.exists()) throw new IllegalStateException("Message unavailable");
            if (!hide && !currentUsernameLower.equals(current.getString("senderUsernameLower"))) {
                throw new IllegalStateException("Only the sender can change this message");
            }
            boolean isLast = messageRef.getId().equals(conversation.getString("lastMessageId"));
            if (!isLast && conversation.getString("lastMessageId") == null) {
                isLast = TextUtils.equals(current.getString("text"), conversation.getString("lastMessage"))
                        && TextUtils.equals(current.getString("senderUsername"), conversation.getString("lastMessageSender"));
            }
            if (hide) {
                transaction.update(messageRef, "hiddenFor", FieldValue.arrayUnion(currentUsernameLower));
                if (isLast) transaction.update(conversationRef, "hiddenLastFor", FieldValue.arrayUnion(currentUsernameLower));
            } else if (deleteAll) {
                transaction.update(messageRef, "deleted", true, "text", "", "photoUrl", FieldValue.delete(), "editedAt", FieldValue.delete());
                if (isLast) transaction.update(conversationRef, "lastMessage", "This message was deleted");
            } else {
                if (Boolean.TRUE.equals(current.getBoolean("deleted"))) throw new IllegalStateException("Message was deleted");
                transaction.update(messageRef, "text", replacement, "editedAt", FieldValue.serverTimestamp());
                if (isLast) transaction.update(conversationRef, "lastMessage", replacement);
            }
            return null;
        }).addOnFailureListener(error -> Toast.makeText(this,
                "Could not update message: " + error.getMessage(), Toast.LENGTH_SHORT).show());
    }

    private void showForwardDialog(String text, String photoUrl) {
        firestore.collection("conversations").whereArrayContains("participants", currentUsernameLower).get()
                .addOnSuccessListener(snapshot -> {
                    if (isFinishing() || isDestroyed()) return;
                    List<DocumentSnapshot> conversations = snapshot.getDocuments();
                    if (conversations.isEmpty()) {
                        Toast.makeText(this, "No conversations to forward to.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String[] labels = new String[conversations.size()];
                    for (int i = 0; i < labels.length; i++) {
                        DocumentSnapshot conversation = conversations.get(i);
                        String label = conversation.getString("title");
                        if (!"group".equals(conversation.getString("type"))) {
                            Object members = conversation.get("participants");
                            Object names = conversation.get("participantNames");
                            if (members instanceof List) {
                                for (Object member : (List<?>) members) {
                                    if (!currentUsernameLower.equals(member)) {
                                        Object name = names instanceof Map ? ((Map<?, ?>) names).get(member) : null;
                                        label = name != null ? name.toString() : String.valueOf(member);
                                        break;
                                    }
                                }
                            }
                        }
                        labels[i] = TextUtils.isEmpty(label) ? "Conversation" : label;
                    }
                    new AlertDialog.Builder(this).setTitle("Forward to")
                            .setItems(labels, (dialog, index) -> forwardMessage(conversations.get(index).getReference(), text, photoUrl))
                            .setNegativeButton("Cancel", null).show();
                }).addOnFailureListener(error -> Toast.makeText(this,
                        "Could not load conversations.", Toast.LENGTH_SHORT).show());
    }

    private void forwardMessage(DocumentReference conversation, String text, String photoUrl) {
        DocumentReference message = conversation.collection("messages").document();
        Map<String, Object> data = new HashMap<>();
        data.put("senderUsername", currentUsername);
        data.put("senderUsernameLower", currentUsernameLower);
        data.put("text", text != null ? text : "");
        if (!TextUtils.isEmpty(photoUrl)) {
            data.put("type", "image");
            data.put("photoUrl", photoUrl);
        }
        data.put("forwarded", true);
        data.put("createdAt", FieldValue.serverTimestamp());
        Map<String, Object> preview = new HashMap<>();
        preview.put("lastMessage", !TextUtils.isEmpty(photoUrl) ? "Photo" : text);
        preview.put("lastMessageId", message.getId());
        preview.put("lastMessageSender", currentUsername);
        preview.put("lastMessageAt", FieldValue.serverTimestamp());
        preview.put("hiddenLastFor", FieldValue.delete());
        WriteBatch batch = firestore.batch();
        batch.set(message, data);
        batch.update(conversation, preview);
        batch.commit().addOnSuccessListener(unused -> Toast.makeText(this, "Message forwarded.", Toast.LENGTH_SHORT).show())
                .addOnFailureListener(error -> Toast.makeText(this, "Could not forward message.", Toast.LENGTH_SHORT).show());
    }

    // ---------------- BOTTOM NAVIGATION ----------------

    private void installSystemBarInsets() {
        hasContentView = true;
        PageInsets.install(this);
    }

    private void setupBottomNavigation() {
        ImageButton chats = findViewById(R.id.navChats);
        ImageButton contacts = findViewById(R.id.navContacts);
        ImageButton profile = findViewById(R.id.navProfile);

        chats.setOnClickListener(v -> showChats());
        contacts.setOnClickListener(v -> showContacts());
        profile.setOnClickListener(v -> showProfile());

        int selectedColor = 0xFFDCEBFF;
        int normalColor = 0xFFFFFFFF;

        chats.setImageTintList(android.content.res.ColorStateList.valueOf(
                currentScreen.equals("chats") ? selectedColor : normalColor));
        contacts.setImageTintList(android.content.res.ColorStateList.valueOf(
                currentScreen.equals("contacts") ? selectedColor : normalColor));
        profile.setImageTintList(android.content.res.ColorStateList.valueOf(
                currentScreen.equals("profile") || currentScreen.equals("settings") ? selectedColor : normalColor));
    }

    // ---------------- CONVERSATION SEARCH ----------------

    private void filterConversations(String query) {
        String searchQuery = query.trim().toLowerCase(Locale.ROOT);
        for (View card : conversationCards) {
            boolean matches = containsText(card, searchQuery);
            card.setVisibility(matches ? View.VISIBLE : View.GONE);
        }
    }

    private boolean containsText(View view, String query) {
        if (query.isEmpty()) {
            return true;
        }
        if (view instanceof TextView) {
            String text = ((TextView) view).getText().toString().toLowerCase(Locale.ROOT);
            return text.contains(query);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsText(group.getChildAt(i), query)) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---------------- HELPERS ----------------

    private List<ContactEntry> extractOtherContacts(List<DocumentSnapshot> docs) {
        List<ContactEntry> entries = new ArrayList<>();
        if (docs == null) {
            return entries;
        }

        for (DocumentSnapshot doc : docs) {
            String usernameLower = doc.getString("usernameLower");
            if (TextUtils.isEmpty(usernameLower)) {
                usernameLower = doc.getId();
            }
            if (usernameLower.equals(currentUsernameLower)) {
                continue;
            }
            String username = doc.getString("username");
            if (TextUtils.isEmpty(username)) {
                username = usernameLower;
            }
            String displayName = doc.getString("displayName");
            if (TextUtils.isEmpty(displayName)) {
                displayName = username;
            }
            String status = doc.getString("status");
            entries.add(new ContactEntry(username, usernameLower, displayName,
                    status != null ? status : "", isRemoteUserOnline(doc),
                    getProfilePhotoValue(doc)));
        }

        Collections.sort(entries, (a, b) -> a.displayName.compareToIgnoreCase(b.displayName));
        return entries;
    }

    private ContactEntry contactFromProfile(DocumentSnapshot doc) {
        return contactFromProfile(doc, false);
    }

    private ContactEntry contactFromProfile(DocumentSnapshot doc, boolean fromSavedPhoneContact) {
        if (doc == null || !doc.exists() || doc.getId().equals(currentUsernameLower)
                || (!fromSavedPhoneContact && !isUsernameSearchEnabled(doc))) return null;
        String usernameLower = doc.getString("usernameLower");
        if (TextUtils.isEmpty(usernameLower)) usernameLower = doc.getId();
        String username = doc.getString("username");
        if (TextUtils.isEmpty(username)) username = usernameLower;
        String displayName = doc.getString("displayName");
        if (TextUtils.isEmpty(displayName)) displayName = username;
        String status = doc.getString("status");
        return new ContactEntry(username, usernameLower, displayName, status != null ? status : "",
                isRemoteUserOnline(doc), getProfilePhotoValue(doc));
    }

    private boolean isUsernameSearchEnabled(DocumentSnapshot doc) {
        Boolean enabled = doc.getBoolean("usernameSearchEnabled");
        return enabled == null || enabled;
    }

    private String normalizePhone(String phone) {
        if (phone == null) return "";
        return phone.replaceAll("[^0-9]", "");
    }

    private String initialOf(String text) {
        if (TextUtils.isEmpty(text)) {
            return "?";
        }
        return text.trim().substring(0, 1).toUpperCase(Locale.ROOT);
    }

    private String formatTimestamp(Timestamp timestamp) {
        if (timestamp == null) {
            return "";
        }
        Date date = timestamp.toDate();
        Calendar now = Calendar.getInstance();
        Calendar target = Calendar.getInstance();
        target.setTime(date);

        boolean sameDay = now.get(Calendar.YEAR) == target.get(Calendar.YEAR)
                && now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR);

        SimpleDateFormat formatter = new SimpleDateFormat(
                sameDay ? "HH:mm" : "MMM d",
                Locale.getDefault()
        );
        return formatter.format(date);
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value,
                getResources().getDisplayMetrics()
        ));
    }

    // ---------------- BACK BUTTON ----------------

    private void setupBackButton() {
        getOnBackPressedDispatcher().addCallback(
                this,
                new OnBackPressedCallback(true) {
                    @Override
                    public void handleOnBackPressed() {
                        if (activePhotoViewer != null && activePhotoViewer.collapse()) {
                            return;
                        }
                        if (currentScreen.equals("other_profile")) {
                            closeOtherProfile();
                        } else if (currentScreen.equals("group_management")) {
                            showConversation();
                        } else if (currentScreen.equals("settings")) {
                            showProfile();
                        } else if (!currentScreen.equals("chats")) {
                            showChats();
                        } else {
                            setEnabled(false);
                            getOnBackPressedDispatcher().onBackPressed();
                        }
                    }
                }
        );
    }
}
