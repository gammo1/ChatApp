package com.example.chatapp;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Patterns;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

public class RegistrationActivity extends AppCompatActivity {

    private EditText usernameInput;
    private EditText phoneInput;
    private EditText passwordInput;
    private EditText confirmPasswordInput;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_registration);

        Toast.makeText(
        this,
        "RegistrationActivity opened!",
        Toast.LENGTH_SHORT
            ).show();

        usernameInput = findViewById(R.id.usernameInput);
        phoneInput = findViewById(R.id.registrationPhoneInput);
        passwordInput = findViewById(R.id.passwordInput);
        confirmPasswordInput = findViewById(R.id.confirmPasswordInput);

        Button continueButton = findViewById(R.id.continueButton);
        TextView loginText = findViewById(R.id.loginText);

        continueButton.setOnClickListener(v -> continueRegistration());

        loginText.setOnClickListener(v -> {
            startActivity(new Intent(this, PhoneAuthActivity.class));
        });
    }

    private void continueRegistration() {

        String username = usernameInput.getText().toString().trim();
        String phone = phoneInput.getText().toString().trim();
        String password = passwordInput.getText().toString();
        String confirmPassword =
                confirmPasswordInput.getText().toString();

        if (TextUtils.isEmpty(username)) {
            usernameInput.setError("Enter a username");
            return;
        }

        if (!username.matches("^[a-zA-Z0-9_]{3,20}$")) {
            usernameInput.setError(
                    "Use 3–20 letters, numbers or underscores"
            );
            return;
        }

        if (TextUtils.isEmpty(phone)) {
            phoneInput.setError("Enter your phone number");
            return;
        }

        if (TextUtils.isEmpty(password) || password.length() < 8) {
            passwordInput.setError(
                    "Password must contain at least 8 characters"
            );
            return;
        }

        if (!password.equals(confirmPassword)) {
            confirmPasswordInput.setError("Passwords do not match");
            return;
        }

        Intent intent = new Intent(
                RegistrationActivity.this,
                PhoneAuthActivity.class
        );

        intent.putExtra("registration_username", username);
        intent.putExtra("registration_phone", phone);
        intent.putExtra("registration_password", password);

        startActivity(intent);
    }
}