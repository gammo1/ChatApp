package com.example.chatapp;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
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
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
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
import com.google.firebase.storage.StorageReference;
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

public class MainActivity extends AppCompatActivity {

    private static final String PROFILE_PREFS = "ChatAppProfile";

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

    private ListenerRegistration chatsListener;
    private ListenerRegistration contactsListener;
    private ListenerRegistration messagesListener;
    private final List<ListenerRegistration> presenceListeners = new ArrayList<>();
    private final List<PresenceBinding> activePresenceBindings = new ArrayList<>();

    private EditText searchInput;
    private ActivityResultLauncher<String[]> photoPicker;
    private ActivityResultLauncher<String> contactsPermission;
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
            if (encoded.startsWith("https://") || encoded.startsWith("gs://")) {
                try {
                    FirebaseStorage.getInstance().getReferenceFromUrl(encoded)
                            .getBytes(20L * 1024L * 1024L)
                            .addOnSuccessListener(bytes -> {
                                Bitmap bitmap = decodePhotoBitmap(bytes);
                                if (bitmap != null) {
                                    image.setImageBitmap(bitmap);
                                    image.setVisibility(View.VISIBLE);
                                    fallback.setVisibility(View.GONE);
                                }
                            });
                } catch (IllegalArgumentException ignored) { }
                return;
            }
            try {
                byte[] bytes = android.util.Base64.decode(encoded, android.util.Base64.DEFAULT);
                Bitmap bitmap = decodePhotoBitmap(bytes);
                if (bitmap != null) {
                    image.setImageBitmap(bitmap);
                    image.setVisibility(View.VISIBLE);
                    fallback.setVisibility(View.GONE);
                }
            } catch (IllegalArgumentException ignored) { }
        }

        void setOnline(boolean online) {
            onlineDot.setVisibility(online ? View.VISIBLE : View.GONE);
        }
    }

    private final class PresenceBinding {
        final AvatarBadge avatar;
        final TextView statusText;
        boolean remoteOnline;

        PresenceBinding(AvatarBadge avatar, TextView statusText, boolean remoteOnline) {
            this.avatar = avatar;
            this.statusText = statusText;
            updatePresence(remoteOnline);
        }

        void updatePresence(boolean online) {
            remoteOnline = online;
            render();
        }

        void render() {
            boolean connected = hasInternetConnection && isActivityStarted;
            boolean visibleOnline = connected && remoteOnline;
            if (avatar != null) avatar.setOnline(visibleOnline);
            if (statusText != null) {
                statusText.setText(!connected ? "Connecting"
                        : visibleOnline ? "Online" : "Last seen recently");
                statusText.setTextColor(visibleOnline ? 0xFF32845A : 0xFF927E70);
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
        contactsPermission = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (granted && currentScreen.equals("contacts")) loadSavedPhoneContacts();
        });

        currentUsername = SessionManager.getUsername(this);
        currentUsernameLower = SessionManager.getUsernameLower(this);
        currentPhone = SessionManager.getPhone(this);
        connectivityManager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        registerNetworkCallback();
        refreshInternetConnection();

        setupBackButton();
        showChats();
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
    }

    @Override
    protected void onStop() {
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
        if (!connected) presence.put("lastSeen", FieldValue.serverTimestamp());
        firestore.collection("profiles").document(currentUsernameLower)
                .set(presence, SetOptions.merge());
    }

    private void registerNetworkCallback() {
        if (connectivityManager == null) return;
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) { refreshInternetConnection(); }
            @Override public void onLost(Network network) { refreshInternetConnection(); }
            @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
                refreshInternetConnection();
            }
        };
        try {
            connectivityManager.registerDefaultNetworkCallback(networkCallback);
        } catch (RuntimeException ignored) { }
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
        TextView connectionStatus = findViewById(R.id.homeConnectionStatus);
        boolean connected = hasInternetConnection && isActivityStarted;
        if (connectionStatus != null) connectionStatus.setText(connected ? "Online" : "Connecting");
        View ownDot = findViewById(R.id.profileOnlineDot);
        if (ownDot != null) ownDot.setVisibility(connected ? View.VISIBLE : View.GONE);
    }

    private boolean isRemoteUserOnline(DocumentSnapshot profile) {
        return hasInternetConnection && isActivityStarted && profile != null
                && Boolean.TRUE.equals(profile.getBoolean("online"));
    }

    private void clearListeners() {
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
        titleView.setTextColor(0xFF3B241C);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        titleView.setTypeface(null, Typeface.BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);

        TextView previewView = new TextView(this);
        previewView.setText(preview);
        previewView.setTextColor(0xFF927E70);
        previewView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        previewView.setSingleLine(true);
        previewView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        previewParams.topMargin = dp(4);
        previewView.setLayoutParams(previewParams);

        textCol.addView(titleView);
        textCol.addView(previewView);

        TextView timeView = new TextView(this);
        timeView.setText(timeText);
        timeView.setTextColor(0xFF927E70);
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
                            binding.updatePresence(Boolean.TRUE.equals(profile.getBoolean("online")));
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
            firestore.collection("profiles").document(key).get()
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
        nameView.setTextColor(0xFF3B241C);
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        nameView.setTypeface(null, Typeface.BOLD);

        String meta = !hasInternetConnection ? "Connecting"
                : entry.online ? "Online" : "Last seen recently";
        TextView statusView = new TextView(this);
        statusView.setText(meta);
        statusView.setTextColor(hasInternetConnection && entry.online ? 0xFF32845A : 0xFF927E70);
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
                    boolean online = Boolean.TRUE.equals(profile.getBoolean("online"));
                    avatar.setPhoto(getProfilePhotoValue(profile));
                    binding.updatePresence(online);
                });
        presenceListeners.add(presenceListener);

        TextView chatLabel = new TextView(this);
        chatLabel.setText("Chat ›");
        chatLabel.setTextColor(0xFF79513D);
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
            accountInfo.setText("@" + currentUsername + " • " + currentPhone);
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
        avatarFrame.setOnClickListener(v -> showProfilePhotoPreview(avatarImage, avatarText));

        ListenerRegistration ownProfileListener = firestore.collection("profiles")
                .document(currentUsernameLower)
                .addSnapshotListener((doc, error) -> {
                    if (error != null || !currentScreen.equals("profile")
                            || doc == null || !doc.exists()) {
                        return;
                    }
                    String remotePhoto = getProfilePhotoValue(doc);
                    if (!TextUtils.isEmpty(remotePhoto)) {
                        setProfileImage(avatarImage, avatarText, remotePhoto);
                    }
                    ownOnlineDot.setVisibility(isRemoteUserOnline(doc)
                            ? View.VISIBLE : View.GONE);
                });
        presenceListeners.add(ownProfileListener);

        LinearLayout gallery = findViewById(R.id.profilePhotoGallery);
        ListenerRegistration galleryListener = firestore.collection("profiles")
                .document(currentUsernameLower).collection("photos")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .addSnapshotListener((photos, error) -> {
                    if (error != null || photos == null || !currentScreen.equals("profile")) return;
                    gallery.removeAllViews();
                    for (DocumentSnapshot photoDoc : photos.getDocuments()) {
                        String url = photoDoc.getString("url");
                        if (TextUtils.isEmpty(url)) continue;
                        ImageView thumbnail = new ImageView(this);
                        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(68), dp(68));
                        params.setMarginEnd(dp(8));
                        thumbnail.setLayoutParams(params);
                        thumbnail.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        thumbnail.setBackgroundResource(R.drawable.bg_avatar);
                        thumbnail.setClipToOutline(true);
                        loadPhotoInto(thumbnail, url, null);
                        thumbnail.setContentDescription("Set profile photo");
                        thumbnail.setOnClickListener(v -> setPrimaryProfilePhoto(url, avatarImage, avatarText));
                        gallery.addView(thumbnail);
                    }
                });
        presenceListeners.add(galleryListener);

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

        darkModeSwitch.setChecked(preferences.getBoolean("dark_mode", false));
        notificationsSwitch.setChecked(preferences.getBoolean("notifications_enabled", true));
        usernameSearchSwitch.setChecked(preferences.getBoolean("username_search_enabled", true));

        darkModeSwitch.setOnCheckedChangeListener((button, enabled) -> {
            preferences.edit().putBoolean("dark_mode", enabled).apply();
            AppCompatDelegate.setDefaultNightMode(enabled
                    ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
        });

        notificationsSwitch.setOnCheckedChangeListener((button, enabled) ->
                preferences.edit().putBoolean("notifications_enabled", enabled).apply());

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

    private void logout() {
        setUserOnline(false);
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
            firestore.collection("profiles").document(key).get().addOnSuccessListener(profile -> {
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
                .setPositiveButton("Delete group", (dialog, which) -> deleteGroupMessagesThenConversation())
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
                        name.setTextColor(0xFF3B241C);
                        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                        row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        if (!username.equals(currentUsernameLower)) {
                            Button remove = new Button(this);
                            remove.setText("Remove");
                            remove.setAllCaps(false);
                            remove.setOnClickListener(v -> new AlertDialog.Builder(this)
                                    .setMessage("Remove " + display + " from the group?")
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

    @SuppressWarnings("unchecked")
    private void removeGroupMember(String usernameLower, boolean leaving) {
        DocumentReference groupRef = firestore.collection("conversations").document(activeConversationId);
        groupRef.get().addOnSuccessListener(group -> {
            if (!group.exists()) {
                showChats();
                return;
            }
            List<String> members = (List<String>) group.get("participants");
            List<String> updatedMembers = members == null ? new ArrayList<>() : new ArrayList<>(members);
            updatedMembers.remove(usernameLower);
            Map<String, Object> names = (Map<String, Object>) group.get("participantNames");
            Map<String, Object> updatedNames = names == null ? new HashMap<>() : new HashMap<>(names);
            updatedNames.remove(usernameLower);
            if (updatedMembers.isEmpty()) {
                deleteGroupMessagesThenConversation();
                return;
            }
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

    private void deleteGroupMessagesThenConversation() {
        CollectionReference messages = firestore.collection("conversations")
                .document(activeConversationId).collection("messages");
        messages.limit(400).get().addOnSuccessListener(snapshot -> {
            if (snapshot.isEmpty()) {
                deleteGroupConversationDocument();
                return;
            }
            WriteBatch batch = firestore.batch();
            for (DocumentSnapshot message : snapshot.getDocuments()) batch.delete(message.getReference());
            batch.commit().addOnSuccessListener(unused -> {
                if (snapshot.size() == 400) deleteGroupMessagesThenConversation();
                else deleteGroupConversationDocument();
            });
        });
    }

    private void deleteGroupConversationDocument() {
        firestore.collection("conversations").document(activeConversationId).delete()
                .addOnSuccessListener(unused -> {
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
            firestore.collection("profiles").document(key).get()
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
                        checkBox.setTextColor(0xFF3B241C);
                        checkBox.setButtonTintList(android.content.res.ColorStateList.valueOf(0xFF79513D));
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
        if (FirebaseAuth.getInstance().getCurrentUser() == null) {
            Toast.makeText(this, "Sign in again to add photos.", Toast.LENGTH_SHORT).show();
            return;
        }
        String photoId = UUID.randomUUID().toString();
        String uid = FirebaseAuth.getInstance().getCurrentUser().getUid();
        StorageReference photoRef = FirebaseStorage.getInstance().getReference()
                .child("profile_photos/" + uid + "/" + photoId);
        photoRef.putFile(uri)
                .continueWithTask(task -> {
                    if (!task.isSuccessful()) throw task.getException();
                    return photoRef.getDownloadUrl();
                })
                .addOnSuccessListener(downloadUri -> {
                    String url = downloadUri.toString();
                    Map<String, Object> photo = new HashMap<>();
                    photo.put("url", url);
                    photo.put("createdAt", FieldValue.serverTimestamp());
                    firestore.collection("profiles").document(currentUsernameLower)
                            .collection("photos").document(photoId).set(photo);
                    setPrimaryProfilePhoto(url, null, null);
                    Toast.makeText(this, "Photo added to your profile.", Toast.LENGTH_SHORT).show();
                })
                .addOnFailureListener(error -> Toast.makeText(this,
                        "Could not upload photo: " + error.getMessage(), Toast.LENGTH_SHORT).show());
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

    private void showProfilePhotoPreview(ImageView avatarImage, TextView fallback) {
        Dialog dialog = new Dialog(this);
        FrameLayout backdrop = new FrameLayout(this);
        backdrop.setBackgroundColor(0xFF3B241C);
        ImageView largeImage = new ImageView(this);
        largeImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        largeImage.setBackgroundResource(R.drawable.bg_group_avatar);
        largeImage.setClipToOutline(true);
        FrameLayout.LayoutParams imageParams = new FrameLayout.LayoutParams(dp(280), dp(280), Gravity.CENTER);
        backdrop.addView(largeImage, imageParams);
        if (avatarImage.getVisibility() == View.VISIBLE && avatarImage.getDrawable() != null) {
            largeImage.setImageDrawable(avatarImage.getDrawable());
        } else {
            TextView largeFallback = new TextView(this);
            largeFallback.setLayoutParams(imageParams);
            largeFallback.setGravity(Gravity.CENTER);
            largeFallback.setText(fallback.getText());
            largeFallback.setTextColor(0xFFFFFFFF);
            largeFallback.setTextSize(TypedValue.COMPLEX_UNIT_SP, 92);
            largeFallback.setBackgroundResource(R.drawable.bg_group_avatar);
            backdrop.addView(largeFallback);
        }
        dialog.setContentView(backdrop);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(0xFF3B241C));
            dialog.getWindow().setLayout(dp(320), dp(340));
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().setLayout(dp(320), dp(340));
        backdrop.setOnClickListener(v -> dialog.dismiss());
    }

    private void loadPhotoInto(ImageView image, String photoValue, Runnable onLoaded) {
        if (TextUtils.isEmpty(photoValue)) return;
        if (photoValue.equals(image.getTag())) return;
        image.setTag(photoValue);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (photoValue.startsWith("https://") || photoValue.startsWith("gs://")) {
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
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / options.inSampleSize > 512) {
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
        } else {
            avatarHost.setOnClickListener(null);
        }
        if (!activeConversationIsGroup && !TextUtils.isEmpty(activeConversationOtherUsernameLower)) {
            final String otherUsername = activeConversationOtherUsernameLower;
            PresenceBinding binding = new PresenceBinding(conversationAvatar, subtitle, false);
            activePresenceBindings.add(binding);
            ListenerRegistration presenceListener = firestore.collection("profiles")
                    .document(otherUsername)
                    .addSnapshotListener((profile, error) -> {
                        if (error != null || profile == null || !profile.exists()) return;
                        boolean online = Boolean.TRUE.equals(profile.getBoolean("online"));
                        conversationAvatar.setPhoto(getProfilePhotoValue(profile));
                        binding.updatePresence(online);
                    });
            presenceListeners.add(presenceListener);
        }

        if (TextUtils.isEmpty(activeConversationId)) {
            emptyMessagesText.setText("No conversation selected.");
            return;
        }

        DocumentReference convoRef = firestore.collection("conversations").document(activeConversationId);

        messagesListener = convoRef.collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .addSnapshotListener((snapshots, error) -> {
                    if (error != null) {
                        emptyMessagesText.setVisibility(View.VISIBLE);
                        emptyMessagesText.setText("Could not load messages: " + error.getMessage());
                        return;
                    }

                    messagesContainer.removeAllViews();

                    if (snapshots == null || snapshots.isEmpty()) {
                        emptyMessagesText.setText("No messages yet. Say hello!");
                        emptyMessagesText.setVisibility(View.VISIBLE);
                        messagesContainer.addView(emptyMessagesText);
                        return;
                    }

                    for (DocumentSnapshot doc : snapshots.getDocuments()) {
                        messagesContainer.addView(buildMessageBubble(doc));
                    }

                    messageScrollView.post(() -> messageScrollView.fullScroll(View.FOCUS_DOWN));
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

    private View buildMessageBubble(DocumentSnapshot doc) {
        String text = doc.getString("text");
        String senderLower = doc.getString("senderUsernameLower");
        String senderName = doc.getString("senderUsername");
        boolean isOutgoing = currentUsernameLower.equals(senderLower);
        String timeText = formatTimestamp(doc.getTimestamp("createdAt"));

        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams wrapperParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        wrapperParams.gravity = isOutgoing ? Gravity.END : Gravity.START;
        wrapperParams.bottomMargin = dp(10);
        wrapper.setLayoutParams(wrapperParams);

        LinearLayout bubble = new LinearLayout(this);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setPadding(dp(14), dp(9), dp(14), dp(9));
        bubble.setBackgroundResource(isOutgoing
                ? R.drawable.bg_message_bubble
                : R.drawable.bg_message_bubble_incoming);

        if (!isOutgoing && activeConversationIsGroup && !TextUtils.isEmpty(senderName)) {
            TextView senderView = new TextView(this);
            senderView.setText(senderName);
            senderView.setTextColor(0xFF79513D);
            senderView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            senderView.setTypeface(null, Typeface.BOLD);
            bubble.addView(senderView);
        }

        TextView textView = new TextView(this);
        textView.setText(text != null ? text : "");
        textView.setTextColor(0xFF3B241C);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        textView.setMaxWidth(dp(260));
        bubble.addView(textView);

        if (!TextUtils.isEmpty(timeText)) {
            TextView timeView = new TextView(this);
            timeView.setText(timeText);
            timeView.setTextColor(0xFF927E70);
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

        wrapper.addView(bubble);
        return wrapper;
    }

    // ---------------- BOTTOM NAVIGATION ----------------

    private void installSystemBarInsets() {
        ViewGroup content = findViewById(android.R.id.content);
        if (content == null || content.getChildCount() == 0) return;
        View root = content.getChildAt(0);
        int left = root.getPaddingLeft();
        int top = root.getPaddingTop();
        int right = root.getPaddingRight();
        int bottom = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            androidx.core.graphics.Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars());
            androidx.core.graphics.Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(left + bars.left, top + bars.top,
                    right + bars.right, bottom + Math.max(bars.bottom, ime.bottom));
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    private void setupBottomNavigation() {
        ImageButton chats = findViewById(R.id.navChats);
        ImageButton contacts = findViewById(R.id.navContacts);
        ImageButton profile = findViewById(R.id.navProfile);

        chats.setOnClickListener(v -> showChats());
        contacts.setOnClickListener(v -> showContacts());
        profile.setOnClickListener(v -> showProfile());

        int selectedColor = 0xFFE8D5C4;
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
                        if (currentScreen.equals("group_management")) {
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
