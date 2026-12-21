package com.example.chatapp;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

public class WelcomeActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_welcome);

        Button registerButton = findViewById(R.id.registerButton);
        Button loginButton = findViewById(R.id.loginButton);

        registerButton.setOnClickListener(v -> {

            Toast.makeText(
                    this,
                    "Register button clicked!",
                    Toast.LENGTH_SHORT
            ).show();

            Intent intent = new Intent(
                    WelcomeActivity.this,
                    RegistrationActivity.class
            );

            startActivity(intent);
        });

        loginButton.setOnClickListener(v -> {
            startActivity(
                    new Intent(this, PhoneAuthActivity.class)
            );
        });
    }
}