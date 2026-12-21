package com.example.chatapp;

import android.os.Bundle;
import android.text.TextUtils;
import android.util.Patterns;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.FirebaseException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.PhoneAuthCredential;
import com.google.firebase.auth.PhoneAuthOptions;
import com.google.firebase.auth.PhoneAuthProvider;

import java.util.concurrent.TimeUnit;

public class PhoneAuthActivity extends AppCompatActivity {

    private FirebaseAuth firebaseAuth;

    private EditText phoneInput;
    private EditText otpInput;

    private Button sendCodeButton;
    private Button verifyCodeButton;
    private Button resendCodeButton;

    private LinearLayout otpSection;
    private TextView authStatus;

    private String verificationId;
    private PhoneAuthProvider.ForceResendingToken resendToken;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_phone_auth);

        firebaseAuth = FirebaseAuth.getInstance();

        phoneInput = findViewById(R.id.phoneInput);
        otpInput = findViewById(R.id.otpInput);

        sendCodeButton = findViewById(R.id.sendCodeButton);
        verifyCodeButton = findViewById(R.id.verifyCodeButton);
        resendCodeButton = findViewById(R.id.resendCodeButton);

        otpSection = findViewById(R.id.otpSection);
        authStatus = findViewById(R.id.authStatus);

        // Check whether the user is already authenticated.
        if (firebaseAuth.getCurrentUser() != null) {
            openMainActivity();
            return;
        }

        sendCodeButton.setOnClickListener(v -> sendVerificationCode());

        verifyCodeButton.setOnClickListener(v -> verifyCode());

        resendCodeButton.setOnClickListener(v -> {
            String phoneNumber = normalizePhoneNumber(
                    phoneInput.getText().toString()
            );

            if (phoneNumber != null) {
                sendVerificationCode(phoneNumber, resendToken);
            }
        });
    }

    // Send SMS verification code
    private void sendVerificationCode() {

        String phoneNumber = normalizePhoneNumber(
                phoneInput.getText().toString()
        );

        if (phoneNumber == null) {
            phoneInput.setError(
                    "Enter a valid number, e.g. +2519XXXXXXXX"
            );
            return;
        }

        sendVerificationCode(phoneNumber, null);
    }

    private void sendVerificationCode(
            String phoneNumber,
            PhoneAuthProvider.ForceResendingToken token
    ) {

        sendCodeButton.setEnabled(false);
        authStatus.setText("Sending verification code...");

        PhoneAuthOptions.Builder optionsBuilder =
                PhoneAuthOptions.newBuilder(firebaseAuth)
                        .setPhoneNumber(phoneNumber)
                        .setTimeout(60L, TimeUnit.SECONDS)
                        .setActivity(this)
                        .setCallbacks(phoneAuthCallbacks);

        if (token != null) {
            optionsBuilder.setForceResendingToken(token);
        }

        PhoneAuthProvider.verifyPhoneNumber(
                optionsBuilder.build()
        );
    }

    // Firebase phone authentication callbacks
    private final PhoneAuthProvider.OnVerificationStateChangedCallbacks
            phoneAuthCallbacks =
            new PhoneAuthProvider.OnVerificationStateChangedCallbacks() {

        @Override
        public void onVerificationCompleted(
                PhoneAuthCredential credential
        ) {
            authStatus.setText("Phone number verified automatically.");

            signInWithCredential(credential);
        }

        @Override
        public void onVerificationFailed(
                FirebaseException exception
        ) {
            sendCodeButton.setEnabled(true);

            authStatus.setText(
                    "Verification failed: " + exception.getMessage()
            );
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

            otpSection.setVisibility(View.VISIBLE);

            authStatus.setText(
                    "Verification code sent. Check your SMS messages."
            );
        }

        @Override
        public void onCodeAutoRetrievalTimeOut(String id) {
            verificationId = id;

            authStatus.setText(
                    "Automatic verification timed out. Enter your OTP."
            );
        }
    };

    // Verify manually entered OTP
    private void verifyCode() {

        String code = otpInput.getText().toString().trim();

        if (verificationId == null) {
            authStatus.setText(
                    "Please request a verification code first."
            );
            return;
        }

        if (TextUtils.isEmpty(code) || code.length() != 6) {
            otpInput.setError("Enter the 6-digit verification code");
            return;
        }

        PhoneAuthCredential credential =
                PhoneAuthProvider.getCredential(
                        verificationId,
                        code
                );

        signInWithCredential(credential);
    }

    // Authenticate the user with Firebase
    private void signInWithCredential(
            PhoneAuthCredential credential
    ) {

        verifyCodeButton.setEnabled(false);

        authStatus.setText("Verifying your phone number...");

        firebaseAuth.signInWithCredential(credential)
                .addOnCompleteListener(this, task -> {

                    verifyCodeButton.setEnabled(true);

                    if (task.isSuccessful()) {

                        Toast.makeText(
                                this,
                                "Phone verification successful!",
                                Toast.LENGTH_SHORT
                        ).show();

                        openMainActivity();

                    } else {

                        String message = task.getException() != null
                                ? task.getException().getMessage()
                                : "Verification failed.";

                        authStatus.setText(message);
                    }
                });
    }

    // Normalize Ethiopian phone numbers to international format
    private String normalizePhoneNumber(String input) {

        if (input == null) {
            return null;
        }

        String number = input.trim().replaceAll("[\\s()-]", "");

        if (number.startsWith("0") && number.length() == 10) {
            number = "+251" + number.substring(1);

        } else if (number.startsWith("251")) {
            number = "+" + number;

        } else if ((number.startsWith("9") ||
                number.startsWith("7")) && number.length() == 9) {
            number = "+251" + number;
        }

        if (!number.matches("^\\+[1-9]\\d{7,14}$")) {
            return null;
        }

        return number;
    }

    private void openMainActivity() {

        startActivity(
                new android.content.Intent(
                        PhoneAuthActivity.this,
                        MainActivity.class
                )
        );

        finish();
    }
}
