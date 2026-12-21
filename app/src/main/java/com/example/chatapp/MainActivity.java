
package com.example.chatapp;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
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
import androidx.activity.OnBackPressedCallback;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private String currentScreen = "chats";

    private EditText searchInput;
    private View[] conversationCards;

    private SharedPreferences preferences;

    private String activeConversationTitle;
    private String activeConversationSubtitle;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        preferences = getSharedPreferences("ChatAppProfile", MODE_PRIVATE);

        setupBackButton();

        showChats();
    }

    // ---------------- CHAT LIST ----------------

    private void showChats() {

        currentScreen = "chats";

        setContentView(R.layout.activity_main);

        setupBottomNavigation();

        searchInput = findViewById(R.id.searchInput);

        conversationCards = new View[]{
                findViewById(R.id.chatAbebe),
                findViewById(R.id.chatSoftwareTeam),
                findViewById(R.id.chatMekdes)
        };

        findViewById(R.id.chatAbebe).setOnClickListener(v -> {
            activeConversationTitle = "Abebe";
            activeConversationSubtitle = "Private conversation";
            showConversation();
        });

        findViewById(R.id.chatSoftwareTeam).setOnClickListener(v -> {
            activeConversationTitle = "Software Engineering Team";
            activeConversationSubtitle = "Group conversation";
            showConversation();
        });

        findViewById(R.id.chatMekdes).setOnClickListener(v -> {
            activeConversationTitle = "Mekdes";
            activeConversationSubtitle = "Private conversation";
            showConversation();
        });

        searchInput.addTextChangedListener(new TextWatcher() {

            @Override
            public void beforeTextChanged(
                    CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(
                    CharSequence s, int start, int before, int count) {

                filterConversations(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    // ---------------- CONTACTS ----------------

    private void showContacts() {

        currentScreen = "contacts";

        setContentView(R.layout.activity_contacts);

        setupBottomNavigation();
    }

    // ---------------- PROFILE ----------------

    private void showProfile() {

        currentScreen = "profile";

        setContentView(R.layout.activity_profile);

        setupBottomNavigation();

        EditText nameInput = findViewById(R.id.profileNameInput);
        EditText statusInput = findViewById(R.id.profileStatusInput);
        Button saveButton = findViewById(R.id.saveProfileButton);
        TextView saveMessage = findViewById(R.id.profileSaveMessage);

        nameInput.setText(preferences.getString("name", ""));
        statusInput.setText(preferences.getString("status", ""));

        saveButton.setOnClickListener(v -> {

            String name = nameInput.getText().toString().trim();
            String status = statusInput.getText().toString().trim();

            if (name.isEmpty()) {
                nameInput.setError("Please enter your name");
                return;
            }

            preferences.edit()
                    .putString("name", name)
                    .putString("status", status)
                    .apply();

            saveMessage.setText("Profile updated successfully.");
        });
    }

    // ---------------- NEW CONVERSATION ----------------

    private void showNewConversation() {

        currentScreen = "new_conversation";

        setContentView(R.layout.activity_new_conversation);

        RadioGroup conversationTypeGroup =
                findViewById(R.id.conversationTypeGroup);

        CheckBox abebe = findViewById(R.id.selectAbebe);
        CheckBox mekdes = findViewById(R.id.selectMekdes);
        CheckBox hana = findViewById(R.id.selectHana);
        CheckBox dawit = findViewById(R.id.selectDawit);

        Button startButton =
                findViewById(R.id.startConversationButton);

        Button cancelButton =
                findViewById(R.id.cancelConversationButton);

        TextView selectionError =
                findViewById(R.id.selectionError);

        CheckBox[] contactCheckBoxes = {
                abebe, mekdes, hana, dawit
        };

        startButton.setOnClickListener(v -> {

            ArrayList<String> selectedContacts = new ArrayList<>();

            for (CheckBox checkBox : contactCheckBoxes) {

                if (checkBox.isChecked()) {
                    selectedContacts.add(
                            checkBox.getText().toString()
                    );
                }
            }

            boolean isGroupConversation =
                    conversationTypeGroup.getCheckedRadioButtonId()
                            == R.id.groupChatOption;

            if (!isGroupConversation && selectedContacts.size() != 1) {

                selectionError.setText(
                        "Select exactly one contact for a private conversation."
                );

                return;
            }

            if (isGroupConversation && selectedContacts.size() < 2) {

                selectionError.setText(
                        "Select at least two contacts for a group conversation."
                );

                return;
            }

            if (isGroupConversation) {

                activeConversationTitle = "Group conversation";

                activeConversationSubtitle =
                        String.join(", ", selectedContacts);

            } else {

                activeConversationTitle = selectedContacts.get(0);

                activeConversationSubtitle = "Private conversation";
            }

            showConversation();
        });

        cancelButton.setOnClickListener(v -> showChats());
    }

    // ---------------- CONVERSATION SCREEN ----------------

    private void showConversation() {

        currentScreen = "conversation";

        setContentView(R.layout.activity_conversation);

        TextView title = findViewById(R.id.conversationTitle);
        TextView subtitle = findViewById(R.id.conversationSubtitle);

        TextView backButton = findViewById(R.id.backToChatsButton);

        EditText messageInput = findViewById(R.id.messageInput);
        Button sendButton = findViewById(R.id.sendMessageButton);

        LinearLayout messagesContainer =
                findViewById(R.id.messagesContainer);

        ScrollView messageScrollView =
                findViewById(R.id.messageScrollView);

        title.setText(activeConversationTitle);
        subtitle.setText(activeConversationSubtitle);

        backButton.setOnClickListener(v -> showChats());

        sendButton.setOnClickListener(v -> {

            String message = messageInput.getText().toString().trim();

            if (message.isEmpty()) {
                return;
            }

            TextView messageBubble = new TextView(this);

            messageBubble.setText(message);
            messageBubble.setTextColor(0xFF3B241C);
            messageBubble.setTextSize(15);
            messageBubble.setPadding(16, 11, 16, 11);
            messageBubble.setBackgroundResource(
                    R.drawable.bg_message_bubble
            );

            LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                    );

            params.gravity = Gravity.END;
            params.bottomMargin = 10;

            messagesContainer.addView(messageBubble, params);

            messageInput.setText("");

            messageScrollView.post(() ->
                    messageScrollView.fullScroll(View.FOCUS_DOWN)
            );
        });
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

        chats.setTextColor(
                currentScreen.equals("chats")
                        ? selectedColor : normalColor
        );

        contacts.setTextColor(
                currentScreen.equals("contacts")
                        ? selectedColor : normalColor
        );

        profile.setTextColor(
                currentScreen.equals("profile")
                        ? selectedColor : normalColor
        );
    }

    // ---------------- CONVERSATION SEARCH ----------------

    private void filterConversations(String query) {

        String searchQuery =
                query.trim().toLowerCase(Locale.ROOT);

        for (View card : conversationCards) {

            boolean matches = containsText(card, searchQuery);

            card.setVisibility(
                    matches ? View.VISIBLE : View.GONE
            );
        }
    }

    private boolean containsText(View view, String query) {

        if (query.isEmpty()) {
            return true;
        }

        if (view instanceof TextView) {

            String text = ((TextView) view)
                    .getText()
                    .toString()
                    .toLowerCase(Locale.ROOT);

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