package com.example.chatapp;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.FirebaseException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.PhoneAuthCredential;
import com.google.firebase.auth.PhoneAuthOptions;
import com.google.firebase.auth.PhoneAuthProvider;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.concurrent.TimeUnit;

public class PhoneAuthActivity extends AppCompatActivity {

    private FirebaseAuth firebaseAuth;
    private FirebaseFirestore firestore;

    private EditText phoneInput;
    private EditText otpInput;
    private Button sendCodeButton;
    private Button verifyCodeButton;
    private Button resendCodeButton;
    private View otpSection;
    private TextView authStatus;

    private String verificationId;
    private String verifiedPhoneNumber;
    private PhoneAuthProvider.ForceResendingToken resendToken;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_phone_auth);
        PageInsets.install(this);

        firebaseAuth = FirebaseAuth.getInstance();
        firestore = FirebaseFirestore.getInstance();

        phoneInput = findViewById(R.id.phoneInput);
        otpInput = findViewById(R.id.otpInput);
        sendCodeButton = findViewById(R.id.sendCodeButton);
        verifyCodeButton = findViewById(R.id.verifyCodeButton);
        resendCodeButton = findViewById(R.id.resendCodeButton);
        otpSection = findViewById(R.id.otpSection);
        authStatus = findViewById(R.id.authStatus);
        TextView goToLoginText = findViewById(R.id.goToLoginText);

        sendCodeButton.setOnClickListener(v -> sendVerificationCode());
        verifyCodeButton.setOnClickListener(v -> verifyCode());
        resendCodeButton.setOnClickListener(v -> resendVerificationCode());
        goToLoginText.setOnClickListener(v -> {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
        });
    }

    // Normalize Ethiopian phone numbers to international E.164 format
    private String normalizePhoneNumber(String input) {
        if (input == null) {
            return null;
        }

        String number = input.trim().replaceAll("[\\s()-]", "");

        if (number.startsWith("0") && number.length() == 10) {
            number = "+251" + number.substring(1);
        } else if (number.startsWith("251") && !number.startsWith("+")) {
            number = "+" + number;
        } else if ((number.startsWith("9") || number.startsWith("7")) && number.length() == 9) {
            number = "+251" + number;
        }

        if (!number.matches("^\\+[1-9]\\d{7,14}$")) {
            return null;
        }

        return number;
    }

    private void sendVerificationCode() {
        String phoneNumber = normalizePhoneNumber(phoneInput.getText().toString());

        if (phoneNumber == null) {
            phoneInput.setError("Enter a valid number, e.g. +2519XXXXXXXX");
            return;
        }

        startPhoneVerification(phoneNumber, null);
    }

    private void resendVerificationCode() {
        String phoneNumber = normalizePhoneNumber(phoneInput.getText().toString());

        if (resendToken == null || phoneNumber == null) {
            authStatus.setText("Please request a new verification code.");
            return;
        }

        startPhoneVerification(phoneNumber, resendToken);
    }

    private void startPhoneVerification(
            String phoneNumber,
            PhoneAuthProvider.ForceResendingToken token
    ) {
        verifiedPhoneNumber = phoneNumber;
        sendCodeButton.setEnabled(false);
        resendCodeButton.setEnabled(false);
        authStatus.setText(token == null
                ? "Sending verification code..."
                : "Resending verification code...");

        PhoneAuthOptions.Builder optionsBuilder =
                PhoneAuthOptions.newBuilder(firebaseAuth)
                        .setPhoneNumber(phoneNumber)
                        .setTimeout(60L, TimeUnit.SECONDS)
                        .setActivity(this)
                        .setCallbacks(phoneAuthCallbacks);

        if (token != null) {
            optionsBuilder.setForceResendingToken(token);
        }

        PhoneAuthProvider.verifyPhoneNumber(optionsBuilder.build());
    }

    private final PhoneAuthProvider.OnVerificationStateChangedCallbacks phoneAuthCallbacks =
            new PhoneAuthProvider.OnVerificationStateChangedCallbacks() {

                @Override
                public void onVerificationCompleted(PhoneAuthCredential credential) {
                    authStatus.setText("Phone number verified automatically. Continuing...");
                    signInWithCredential(credential);
                }

                @Override
                public void onVerificationFailed(FirebaseException exception) {
                    sendCodeButton.setEnabled(true);
                    resendCodeButton.setEnabled(true);
                    authStatus.setText("Verification failed: " + exception.getMessage());
                }

                @Override
                public void onCodeSent(
                        String id,
                        PhoneAuthProvider.ForceResendingToken token
                ) {
                    super.onCodeSent(id, token);
                    verificationId = id;
                    resendToken = token;

                    sendCodeButton.setEnabled(true);
                    resendCodeButton.setEnabled(true);
                    otpSection.setVisibility(View.VISIBLE);
                    authStatus.setText("Verification code sent. Enter your 6-digit OTP.");
                }

                @Override
                public void onCodeAutoRetrievalTimeOut(String id) {
                    verificationId = id;
                    authStatus.setText("Auto-verification timed out. Enter your 6-digit code.");
                }
            };

    private void verifyCode() {
        String code = otpInput.getText().toString().trim();

        if (verificationId == null) {
            authStatus.setText("Please request a verification code first.");
            return;
        }

        if (TextUtils.isEmpty(code) || code.length() != 6) {
            otpInput.setError("Enter the 6-digit verification code");
            return;
        }

        PhoneAuthCredential credential = PhoneAuthProvider.getCredential(verificationId, code);
        signInWithCredential(credential);
    }

    private void signInWithCredential(PhoneAuthCredential credential) {
        verifyCodeButton.setEnabled(false);
        sendCodeButton.setEnabled(false);
        resendCodeButton.setEnabled(false);
        authStatus.setText("Verifying your phone number...");

        firebaseAuth.signInWithCredential(credential)
                .addOnCompleteListener(this, task -> {
                    if (task.isSuccessful()) {
                        FirebaseUser user = firebaseAuth.getCurrentUser();
                        if (user == null) {
                            enableButtons();
                            authStatus.setText("Verification succeeded, but user session is missing.");
                            return;
                        }

                        String phone = user.getPhoneNumber() != null && !user.getPhoneNumber().isEmpty()
                                ? user.getPhoneNumber()
                                : verifiedPhoneNumber;
                        checkExistingRegistration(user.getUid(), phone);
                    } else {
                        enableButtons();
                        Exception exception = task.getException();
                        if (exception instanceof FirebaseAuthInvalidCredentialsException) {
                            authStatus.setText("Invalid verification code.");
                        } else {
                            authStatus.setText("Sign-in failed: "
                                    + (exception != null ? exception.getMessage() : "Unknown error"));
                        }
                    }
                });
    }

    private void checkExistingRegistration(String uid, String phone) {
        authStatus.setText("Checking account status...");

        firestore.collection("phone_users")
                .document(uid)
                .get()
                .addOnSuccessListener(document -> {
                    if (document.exists()) {
                        String existingUsername = document.getString("username");
                        if (!TextUtils.isEmpty(existingUsername)) {
                            String usernameLower = document.getString("usernameLower");
                            if (TextUtils.isEmpty(usernameLower)) usernameLower = existingUsername.toLowerCase(java.util.Locale.ROOT);
                            SessionManager.saveSession(this, uid, existingUsername, phone, usernameLower);
                            firestore.collection("profiles")
                                    .document(usernameLower)
                                    .get()
                                    .addOnSuccessListener(profileDoc -> {
                                        String displayName = profileDoc.exists()
                                                ? profileDoc.getString("displayName")
                                                : null;
                                        String status = profileDoc.exists()
                                                ? profileDoc.getString("status")
                                                : null;
                                        saveLocalProfileAndEnter(
                                                !TextUtils.isEmpty(displayName) ? displayName : existingUsername,
                                                status != null ? status : "Available",
                                                existingUsername
                                        );
                                    })
                                    .addOnFailureListener(err -> saveLocalProfileAndEnter(
                                            existingUsername,
                                            "Available",
                                            existingUsername
                                    ));
                            return;
                        }
                    }

                    openRegistrationActivity(uid, phone);
                })
                .addOnFailureListener(e -> {
                    enableButtons();
                    authStatus.setText("Could not check account status: " + e.getMessage());
                });
    }

    private void enableButtons() {
        sendCodeButton.setEnabled(true);
        verifyCodeButton.setEnabled(true);
        resendCodeButton.setEnabled(true);
    }

    private void openRegistrationActivity(String uid, String phone) {
        Intent intent = new Intent(PhoneAuthActivity.this, RegistrationActivity.class);
        intent.putExtra("verified_uid", uid);
        intent.putExtra("verified_phone", phone);
        startActivity(intent);
        finish();
    }

    private void saveLocalProfileAndEnter(
            String displayName,
            String status,
            String existingUsername
    ) {
        SharedPreferences profilePrefs = getSharedPreferences("ChatAppProfile", MODE_PRIVATE);
        profilePrefs.edit()
                .putString("name", displayName)
                .putString("status", status)
                .apply();
        Toast.makeText(
                this,
                "Welcome back, " + existingUsername + "! You already have an account.",
                Toast.LENGTH_SHORT
        ).show();
        openMainActivity();
    }

    private void openMainActivity() {
        Intent intent = new Intent(PhoneAuthActivity.this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
