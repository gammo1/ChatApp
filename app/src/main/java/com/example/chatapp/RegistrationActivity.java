package com.example.chatapp;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class RegistrationActivity extends AppCompatActivity {

    private static final String ERROR_USERNAME_TAKEN = "USERNAME_TAKEN";
    private static final String ERROR_PHONE_REGISTERED = "PHONE_ALREADY_REGISTERED";

    private FirebaseAuth firebaseAuth;
    private FirebaseFirestore firestore;

    private String verifiedUid;
    private String verifiedPhone;

    private EditText usernameInput;
    private EditText passwordInput;
    private EditText confirmPasswordInput;
    private Button continueButton;
    private TextView registrationStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_registration);
        PageInsets.install(this);

        firebaseAuth = FirebaseAuth.getInstance();
        firestore = FirebaseFirestore.getInstance();

        FirebaseUser currentUser = firebaseAuth.getCurrentUser();
        if (currentUser == null) {
            Toast.makeText(
                    this,
                    "Please verify your phone number first.",
                    Toast.LENGTH_SHORT
            ).show();
            startActivity(new Intent(this, PhoneAuthActivity.class));
            finish();
            return;
        }

        verifiedUid = getIntent().getStringExtra("verified_uid");
        if (TextUtils.isEmpty(verifiedUid)) {
            verifiedUid = currentUser.getUid();
        }

        verifiedPhone = getIntent().getStringExtra("verified_phone");
        if (TextUtils.isEmpty(verifiedPhone)) {
            verifiedPhone = currentUser.getPhoneNumber() != null
                    ? currentUser.getPhoneNumber()
                    : "";
        }

        TextView verifiedPhoneText = findViewById(R.id.verifiedPhoneText);
        usernameInput = findViewById(R.id.usernameInput);
        passwordInput = findViewById(R.id.passwordInput);
        confirmPasswordInput = findViewById(R.id.confirmPasswordInput);
        continueButton = findViewById(R.id.continueButton);
        registrationStatus = findViewById(R.id.registrationStatus);
        TextView loginText = findViewById(R.id.loginText);

        verifiedPhoneText.setText(TextUtils.isEmpty(verifiedPhone)
                ? "Phone number verified"
                : "Verified phone: " + verifiedPhone);

        continueButton.setOnClickListener(v -> completeRegistration());

        loginText.setOnClickListener(v -> {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
        });
    }

    private void completeRegistration() {
        String username = usernameInput.getText().toString().trim();
        String password = passwordInput.getText().toString();
        String confirmPassword = confirmPasswordInput.getText().toString();

        if (TextUtils.isEmpty(username)) {
            usernameInput.setError("Enter a username");
            return;
        }

        if (!username.matches("^[a-zA-Z0-9_]{3,20}$")) {
            usernameInput.setError("Use 3–20 letters, numbers or underscores");
            return;
        }

        if (password.length() < 8) {
            passwordInput.setError("Password must contain at least 8 characters");
            return;
        }

        if (!password.equals(confirmPassword)) {
            confirmPasswordInput.setError("Passwords do not match");
            return;
        }

        String usernameLower = username.toLowerCase(Locale.ROOT);
        String salt = PasswordUtils.generateSalt();
        String passwordHash = PasswordUtils.hashPassword(password, salt);

        continueButton.setEnabled(false);
        registrationStatus.setText("Creating your account...");

        DocumentReference userRef = firestore.collection("users").document(usernameLower);
        DocumentReference profileRef = firestore.collection("profiles").document(usernameLower);
        DocumentReference phoneRef = firestore.collection("phone_users").document(verifiedUid);

        Map<String, Object> userDoc = new HashMap<>();
        userDoc.put("uid", verifiedUid);
        userDoc.put("username", username);
        userDoc.put("usernameLower", usernameLower);
        userDoc.put("phone", verifiedPhone);
        userDoc.put("passwordSalt", salt);
        userDoc.put("passwordHash", passwordHash);
        userDoc.put("createdAt", FieldValue.serverTimestamp());

        Map<String, Object> profileDoc = new HashMap<>();
        profileDoc.put("uid", verifiedUid);
        profileDoc.put("username", username);
        profileDoc.put("usernameLower", usernameLower);
        profileDoc.put("displayName", username);
        profileDoc.put("status", "Available");
        profileDoc.put("usernameSearchEnabled", true);
        profileDoc.put("updatedAt", FieldValue.serverTimestamp());

        Map<String, Object> phoneDoc = new HashMap<>();
        phoneDoc.put("username", username);
        phoneDoc.put("usernameLower", usernameLower);
        phoneDoc.put("phone", verifiedPhone);
        phoneDoc.put("phoneDigits", verifiedPhone.replaceAll("[^0-9]", ""));
        phoneDoc.put("createdAt", FieldValue.serverTimestamp());

        firestore.runTransaction(transaction -> {
            DocumentSnapshot existingUsername = transaction.get(userRef);
            if (existingUsername.exists()) {
                throw new FirebaseFirestoreException(
                        ERROR_USERNAME_TAKEN,
                        FirebaseFirestoreException.Code.ALREADY_EXISTS
                );
            }

            DocumentSnapshot existingPhone = transaction.get(phoneRef);
            if (existingPhone.exists()) {
                throw new FirebaseFirestoreException(
                        ERROR_PHONE_REGISTERED,
                        FirebaseFirestoreException.Code.ALREADY_EXISTS
                );
            }

            transaction.set(userRef, userDoc);
            transaction.set(profileRef, profileDoc);
            transaction.set(phoneRef, phoneDoc);
            return null;
        }).addOnSuccessListener(unused -> {
            SessionManager.saveSession(this, verifiedUid, username, verifiedPhone);

            SharedPreferences profilePrefs = getSharedPreferences("ChatAppProfile", MODE_PRIVATE);
            profilePrefs.edit()
                    .putString("name", username)
                    .putString("status", "Available")
                    .apply();

            Toast.makeText(this, "Account created! Welcome, " + username + ".", Toast.LENGTH_SHORT).show();
            openMainActivity();
        }).addOnFailureListener(e -> {
            continueButton.setEnabled(true);
            String message = e.getMessage() != null ? e.getMessage() : "Unknown error";

            if (message.contains(ERROR_USERNAME_TAKEN)) {
                usernameInput.setError("That username is already taken");
                registrationStatus.setText("Please choose a different username.");
            } else if (message.contains(ERROR_PHONE_REGISTERED)) {
                registrationStatus.setText("This phone number already has an account. Please log in.");
            } else {
                registrationStatus.setText("Could not create account: " + message);
            }
        });
    }

    private void openMainActivity() {
        Intent intent = new Intent(RegistrationActivity.this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
