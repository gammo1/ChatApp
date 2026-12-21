package com.example.chatapp;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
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
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.firestore.WriteBatch;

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

public class MainActivity extends AppCompatActivity {

    private static final String PROFILE_PREFS = "ChatAppProfile";

    private String currentScreen = "chats";
    private String currentUsername;
    private String currentUsernameLower;
    private String currentPhone;

    private FirebaseFirestore firestore;
    private SharedPreferences preferences;

    private ListenerRegistration chatsListener;
    private ListenerRegistration contactsListener;
    private ListenerRegistration messagesListener;

    private EditText searchInput;
    private final List<View> conversationCards = new ArrayList<>();

    private String activeConversationId;
    private String activeConversationTitle;
    private String activeConversationSubtitle;
    private boolean activeConversationIsGroup;

    private static class ContactEntry {
        final String username;
        final String usernameLower;
        final String displayName;
        final String status;

        ContactEntry(String username, String usernameLower, String displayName, String status) {
            this.username = username;
            this.usernameLower = usernameLower;
            this.displayName = displayName;
            this.status = status;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (!SessionManager.isLoggedIn(this)) {
            startActivity(new Intent(this, WelcomeActivity.class));
            finish();
            return;
        }

        firestore = FirebaseFirestore.getInstance();
        preferences = getSharedPreferences(PROFILE_PREFS, MODE_PRIVATE);

        currentUsername = SessionManager.getUsername(this);
        currentUsernameLower = SessionManager.getUsernameLower(this);
        currentPhone = SessionManager.getPhone(this);

        setupBackButton();
        showChats();
    }

    @Override
    protected void onDestroy() {
        clearListeners();
        super.onDestroy();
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
    }

    // ---------------- CHAT LIST ----------------

    private void showChats() {
        clearListeners();
        currentScreen = "chats";
        setContentView(R.layout.activity_main);
        setupBottomNavigation();

        TextView subtitle = findViewById(R.id.chatsSubtitle);
        if (!TextUtils.isEmpty(currentUsername)) {
            subtitle.setText("Signed in as @" + currentUsername);
        }

        Button newConversationButton = findViewById(R.id.newConversationButton);
        newConversationButton.setOnClickListener(v -> showNewConversation());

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
        if (!isGroup && participants != null) {
            for (String member : participants) {
                if (!member.equals(currentUsernameLower)) {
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

        TextView avatar = new TextView(this);
        LinearLayout.LayoutParams avatarParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        avatar.setLayoutParams(avatarParams);
        avatar.setGravity(Gravity.CENTER);
        avatar.setText(initialOf(title));
        avatar.setTextColor(0xFFFFFFFF);
        avatar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        avatar.setTypeface(null, Typeface.BOLD);
        avatar.setBackgroundResource(isGroup ? R.drawable.bg_group_avatar : R.drawable.bg_avatar);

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

        card.addView(avatar);
        card.addView(textCol);
        card.addView(timeView);

        final String finalTitle = title;
        final String finalSubtitle = subtitle;
        card.setOnClickListener(v -> {
            activeConversationId = conversationId;
            activeConversationTitle = finalTitle;
            activeConversationSubtitle = finalSubtitle;
            activeConversationIsGroup = isGroup;
            showConversation();
        });

        return card;
    }

    // ---------------- CONTACTS ----------------

    private void showContacts() {
        clearListeners();
        currentScreen = "contacts";
        setContentView(R.layout.activity_contacts);
        setupBottomNavigation();

        LinearLayout contactsContainer = findViewById(R.id.contactsContainer);
        TextView emptyContactsText = findViewById(R.id.emptyContactsText);

        contactsListener = firestore.collection("profiles")
                .addSnapshotListener((snapshots, error) -> {
                    if (error != null) {
                        emptyContactsText.setVisibility(View.VISIBLE);
                        emptyContactsText.setText("Could not load contacts: " + error.getMessage());
                        return;
                    }

                    contactsContainer.removeAllViews();
                    List<ContactEntry> entries = extractOtherContacts(snapshots != null ? snapshots.getDocuments() : null);

                    if (entries.isEmpty()) {
                        emptyContactsText.setVisibility(View.VISIBLE);
                        emptyContactsText.setText(
                                "No other users yet.\nRegister a second test phone number to start chatting!"
                        );
                        return;
                    }

                    emptyContactsText.setVisibility(View.GONE);
                    for (ContactEntry entry : entries) {
                        contactsContainer.addView(buildContactCard(entry));
                    }
                });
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

        TextView avatar = new TextView(this);
        avatar.setLayoutParams(new LinearLayout.LayoutParams(dp(46), dp(46)));
        avatar.setGravity(Gravity.CENTER);
        avatar.setText(initialOf(entry.displayName));
        avatar.setTextColor(0xFFFFFFFF);
        avatar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        avatar.setTypeface(null, Typeface.BOLD);
        avatar.setBackgroundResource(R.drawable.bg_avatar);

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

        String meta = "@" + entry.username
                + (!TextUtils.isEmpty(entry.status) ? " • " + entry.status : "");
        TextView statusView = new TextView(this);
        statusView.setText(meta);
        statusView.setTextColor(0xFF927E70);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        statusParams.topMargin = dp(3);
        statusView.setLayoutParams(statusParams);

        textCol.addView(nameView);
        textCol.addView(statusView);

        TextView chatLabel = new TextView(this);
        chatLabel.setText("Chat ›");
        chatLabel.setTextColor(0xFF79513D);
        chatLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        chatLabel.setTypeface(null, Typeface.BOLD);

        card.addView(avatar);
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
        setupBottomNavigation();

        TextView avatarText = findViewById(R.id.profileAvatarText);
        TextView accountInfo = findViewById(R.id.profileAccountInfo);
        EditText nameInput = findViewById(R.id.profileNameInput);
        EditText statusInput = findViewById(R.id.profileStatusInput);
        Button saveButton = findViewById(R.id.saveProfileButton);
        Button logoutButton = findViewById(R.id.logoutButton);
        TextView saveMessage = findViewById(R.id.profileSaveMessage);

        String savedName = preferences.getString("name", currentUsername);
        String savedStatus = preferences.getString("status", "Available");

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
        nameInput.setText(savedName);
        statusInput.setText(savedStatus);

        firestore.collection("profiles")
                .document(currentUsernameLower)
                .get()
                .addOnSuccessListener(doc -> {
                    if (!currentScreen.equals("profile") || !doc.exists()) {
                        return;
                    }
                    String remoteName = doc.getString("displayName");
                    String remoteStatus = doc.getString("status");
                    if (!TextUtils.isEmpty(remoteName)) {
                        nameInput.setText(remoteName);
                        avatarText.setText(initialOf(remoteName));
                        preferences.edit().putString("name", remoteName).apply();
                    }
                    if (remoteStatus != null) {
                        statusInput.setText(remoteStatus);
                        preferences.edit().putString("status", remoteStatus).apply();
                    }
                });

        saveButton.setOnClickListener(v -> {
            String name = nameInput.getText().toString().trim();
            String status = statusInput.getText().toString().trim();

            if (name.isEmpty()) {
                nameInput.setError("Please enter your name");
                return;
            }

            saveButton.setEnabled(false);
            saveMessage.setText("Saving...");

            Map<String, Object> updates = new HashMap<>();
            updates.put("username", currentUsername);
            updates.put("usernameLower", currentUsernameLower);
            updates.put("displayName", name);
            updates.put("status", status);
            updates.put("updatedAt", FieldValue.serverTimestamp());

            firestore.collection("profiles")
                    .document(currentUsernameLower)
                    .set(updates, SetOptions.merge())
                    .addOnSuccessListener(unused -> {
                        saveButton.setEnabled(true);
                        preferences.edit()
                                .putString("name", name)
                                .putString("status", status)
                                .apply();
                        avatarText.setText(initialOf(name));
                        saveMessage.setText("Profile updated successfully.");
                    })
                    .addOnFailureListener(e -> {
                        saveButton.setEnabled(true);
                        saveMessage.setText("Could not update profile: " + e.getMessage());
                    });
        });

        logoutButton.setOnClickListener(v -> {
            clearListeners();
            FirebaseAuth.getInstance().signOut();
            SessionManager.clearSession(this);
            preferences.edit().clear().apply();

            Intent intent = new Intent(MainActivity.this, WelcomeActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
        });
    }

    // ---------------- NEW CONVERSATION ----------------

    private void showNewConversation() {
        clearListeners();
        currentScreen = "new_conversation";
        setContentView(R.layout.activity_new_conversation);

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

        firestore.collection("profiles")
                .get()
                .addOnSuccessListener(snapshots -> {
                    if (!currentScreen.equals("new_conversation")) {
                        return;
                    }

                    selectableContainer.removeAllViews();
                    List<ContactEntry> entries = extractOtherContacts(snapshots.getDocuments());

                    if (entries.isEmpty()) {
                        loadingText.setText("No other registered users found yet.");
                        selectableContainer.addView(loadingText);
                        startButton.setEnabled(false);
                        return;
                    }

                    for (ContactEntry entry : entries) {
                        CheckBox checkBox = new CheckBox(this);
                        checkBox.setText(entry.displayName + " (@" + entry.username + ")");
                        checkBox.setTextColor(0xFF3B241C);
                        checkBox.setButtonTintList(
                                android.content.res.ColorStateList.valueOf(0xFF79513D)
                        );
                        selectableContainer.addView(checkBox);
                        contactCheckBoxes.add(checkBox);
                        contactEntries.add(entry);
                    }
                })
                .addOnFailureListener(e -> {
                    loadingText.setText("Failed to load contacts: " + e.getMessage());
                    startButton.setEnabled(false);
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

            if (isGroup && selected.size() < 2) {
                selectionError.setText("Select at least two contacts for a group conversation.");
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

        String groupTitle = !TextUtils.isEmpty(customGroupName)
                ? customGroupName
                : String.join(", ", selectedNames);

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

        TextView title = findViewById(R.id.conversationTitle);
        TextView subtitle = findViewById(R.id.conversationSubtitle);
        TextView backButton = findViewById(R.id.backToChatsButton);
        EditText messageInput = findViewById(R.id.messageInput);
        Button sendButton = findViewById(R.id.sendMessageButton);
        LinearLayout messagesContainer = findViewById(R.id.messagesContainer);
        TextView emptyMessagesText = findViewById(R.id.emptyMessagesText);
        ScrollView messageScrollView = findViewById(R.id.messageScrollView);

        title.setText(activeConversationTitle);
        subtitle.setText(activeConversationSubtitle);
        backButton.setOnClickListener(v -> showChats());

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

    private void setupBottomNavigation() {
        TextView chats = findViewById(R.id.navChats);
        TextView contacts = findViewById(R.id.navContacts);
        TextView profile = findViewById(R.id.navProfile);

        chats.setOnClickListener(v -> showChats());
        contacts.setOnClickListener(v -> showContacts());
        profile.setOnClickListener(v -> showProfile());

        int selectedColor = 0xFFE8D5C4;
        int normalColor = 0xFFFFFFFF;

        chats.setTextColor(currentScreen.equals("chats") ? selectedColor : normalColor);
        contacts.setTextColor(currentScreen.equals("contacts") ? selectedColor : normalColor);
        profile.setTextColor(currentScreen.equals("profile") ? selectedColor : normalColor);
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
            entries.add(new ContactEntry(username, usernameLower, displayName, status != null ? status : ""));
        }

        Collections.sort(entries, (a, b) -> a.displayName.compareToIgnoreCase(b.displayName));
        return entries;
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
                        if (!currentScreen.equals("chats")) {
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