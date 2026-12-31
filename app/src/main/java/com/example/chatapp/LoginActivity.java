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

import com.google.firebase.firestore.FirebaseFirestore;

import java.util.Locale;

public class LoginActivity extends AppCompatActivity {

    private FirebaseFirestore firestore;

    private EditText usernameInput;
    private EditText passwordInput;
    private Button loginButton;
    private TextView loginStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);
        PageInsets.install(this);

        firestore = FirebaseFirestore.getInstance();

        usernameInput = findViewById(R.id.loginUsernameInput);
        passwordInput = findViewById(R.id.loginPasswordInput);
        loginButton = findViewById(R.id.loginSubmitButton);
        loginStatus = findViewById(R.id.loginStatus);
        TextView goToRegisterText = findViewById(R.id.goToRegisterText);

        loginButton.setOnClickListener(v -> attemptLogin());

        goToRegisterText.setOnClickListener(v -> {
            startActivity(new Intent(this, PhoneAuthActivity.class));
            finish();
        });
    }

    private void attemptLogin() {
        String username = usernameInput.getText().toString().trim();
        String password = passwordInput.getText().toString();

        if (TextUtils.isEmpty(username)) {
            usernameInput.setError("Enter your username");
            return;
        }

        if (TextUtils.isEmpty(password)) {
            passwordInput.setError("Enter your password");
            return;
        }

        String usernameLower = username.toLowerCase(Locale.ROOT);

        loginButton.setEnabled(false);
        loginStatus.setText("Signing in...");

        firestore.collection("users")
                .document(usernameLower)
                .get()
                .addOnSuccessListener(document -> {
                    if (!document.exists() || !usernameLower.equals(document.getString("usernameLower"))) {
                        loginButton.setEnabled(true);
                        loginStatus.setText("Invalid username or password.");
                        return;
                    }

                    String salt = document.getString("passwordSalt");
                    String storedHash = document.getString("passwordHash");

                    if (!PasswordUtils.verifyPassword(password, salt, storedHash)) {
                        loginButton.setEnabled(true);
                        loginStatus.setText("Invalid username or password.");
                        return;
                    }

                    String uid = document.getString("uid");
                    String canonicalUsername = document.getString("username");
                    String phone = document.getString("phone");
                    String accountId = document.getString("accountId");
                    if (TextUtils.isEmpty(accountId)) accountId = usernameLower;

                    if (TextUtils.isEmpty(canonicalUsername)) {
                        canonicalUsername = username;
                    }

                    SessionManager.saveSession(
                            this,
                            uid != null ? uid : "",
                            canonicalUsername,
                            phone != null ? phone : "", accountId
                    );

                    final String resolvedUsername = canonicalUsername;
                    firestore.collection("profiles")
                            .document(accountId)
                            .get()
                            .addOnSuccessListener(profileDoc -> {
                                String displayName = profileDoc.exists()
                                        ? profileDoc.getString("displayName")
                                        : null;
                                String status = profileDoc.exists()
                                        ? profileDoc.getString("status")
                                        : null;
                                saveLocalProfileAndEnter(
                                        !TextUtils.isEmpty(displayName) ? displayName : resolvedUsername,
                                        status != null ? status : "Available",
                                        resolvedUsername
                                );
                            })
                            .addOnFailureListener(err -> saveLocalProfileAndEnter(
                                    resolvedUsername,
                                    "Available",
                                    resolvedUsername
                            ));
                })
                .addOnFailureListener(e -> {
                    loginButton.setEnabled(true);
                    loginStatus.setText("Login failed: " + e.getMessage());
                });
    }

    private void saveLocalProfileAndEnter(
            String displayName,
            String status,
            String canonicalUsername
    ) {
        SharedPreferences profilePrefs = getSharedPreferences("ChatAppProfile", MODE_PRIVATE);
        profilePrefs.edit()
                .putString("name", displayName)
                .putString("status", status)
                .apply();

        Toast.makeText(
                this,
                "Welcome back, " + canonicalUsername + "!",
                Toast.LENGTH_SHORT
        ).show();
        openMainActivity();
    }

    private void openMainActivity() {
        Intent intent = new Intent(LoginActivity.this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
