
package com.example.chatapp;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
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
    private View otpSection;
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

        sendCodeButton.setOnClickListener(v -> sendVerificationCode());
        verifyCodeButton.setOnClickListener(v -> verifyCode());
        resendCodeButton.setOnClickListener(v -> resendVerificationCode());

        if (firebaseAuth.getCurrentUser() != null) {
            openMainActivity();
        }
    }

    private String normalizePhoneNumber(String number) {

        number = number.trim().replaceAll("[\\s-]", "");

        if (number.startsWith("09") && number.length() == 10) {
            return "+251" + number.substring(1);
        }

        if (number.startsWith("9") && number.length() == 9) {
            return "+251" + number;
        }

        if (number.startsWith("7") && number.length() == 9) {
            return "+251" + number;
        }

        if (number.startsWith("251")) {
            return "+" + number;
        }

        if (number.startsWith("+")) {
            return number;
        }

        return "";
    }

    private void sendVerificationCode() {

        String phoneNumber = normalizePhoneNumber(
                phoneInput.getText().toString()
        );

        if (TextUtils.isEmpty(phoneNumber)) {
            phoneInput.setError("Enter a valid Ethiopian phone number");
            return;
        }

        authStatus.setText("Sending verification code...");
        sendCodeButton.setEnabled(false);

        PhoneAuthOptions options =
                PhoneAuthOptions.newBuilder(firebaseAuth)
                        .setPhoneNumber(phoneNumber)
                        .setTimeout(60L, TimeUnit.SECONDS)
                        .setActivity(this)
                        .setCallbacks(phoneAuthCallbacks)
                        .build();

        PhoneAuthProvider.verifyPhoneNumber(options);
    }

    private final PhoneAuthProvider.OnVerificationStateChangedCallbacks
            phoneAuthCallbacks =
            new PhoneAuthProvider.OnVerificationStateChangedCallbacks() {

        @Override
        public void onVerificationCompleted(
                PhoneAuthCredential credential) {

            authStatus.setText("Phone number verified. Signing in...");
            signInWithCredential(credential);
        }

        @Override
        public void onVerificationFailed(
                com.google.firebase.FirebaseException exception) {

            sendCodeButton.setEnabled(true);

            authStatus.setText(
                    "Verification failed: " + exception.getMessage()
            );
        }

        @Override
        public void onCodeSent(
                String id,
                PhoneAuthProvider.ForceResendingToken token) {

            verificationId = id;
            resendToken = token;

            otpSection.setVisibility(View.VISIBLE);
            sendCodeButton.setEnabled(true);

            authStatus.setText("Verification code sent. Enter your OTP.");
        }
    };

    private void verifyCode() {

        String code = otpInput.getText().toString().trim();

        if (code.length() != 6) {
            otpInput.setError("Enter the 6-digit verification code");
            return;
        }

        if (verificationId == null) {
            authStatus.setText("Request a verification code first.");
            return;
        }

        PhoneAuthCredential credential =
                PhoneAuthProvider.getCredential(verificationId, code);

        signInWithCredential(credential);
    }

    private void resendVerificationCode() {

        String phoneNumber = normalizePhoneNumber(
                phoneInput.getText().toString()
        );

        if (resendToken == null || TextUtils.isEmpty(phoneNumber)) {
            authStatus.setText("Please request a new verification code.");
            return;
        }

        authStatus.setText("Resending verification code...");

        PhoneAuthOptions options =
                PhoneAuthOptions.newBuilder(firebaseAuth)
                        .setPhoneNumber(phoneNumber)
                        .setTimeout(60L, TimeUnit.SECONDS)
                        .setActivity(this)
                        .setCallbacks(phoneAuthCallbacks)
                        .setForceResendingToken(resendToken)
                        .build();

        PhoneAuthProvider.verifyPhoneNumber(options);
    }

    private void signInWithCredential(PhoneAuthCredential credential) {

        firebaseAuth.signInWithCredential(credential)
                .addOnCompleteListener(this, task -> {

                    if (task.isSuccessful()) {
                        authStatus.setText("Successfully signed in!");
                        openMainActivity();

                    } else {
                        Exception exception = task.getException();

                        if (exception instanceof
                                FirebaseAuthInvalidCredentialsException) {
                            authStatus.setText("Invalid verification code.");
                        } else {
                            authStatus.setText(
                                    "Sign-in failed: " +
                                            (exception != null
                                                    ? exception.getMessage()
                                                    : "Unknown error")
                            );
                        }
                    }
                });
    }

    private void openMainActivity() {

        Intent intent = new Intent(
                PhoneAuthActivity.this,
                MainActivity.class
        );

        startActivity(intent);
        finish();
    }
}
