package com.example.chatapp;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;

import androidx.appcompat.app.AppCompatActivity;

public class WelcomeActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_welcome);
        PageInsets.install(this);

        Button registerButton = findViewById(R.id.registerButton);
        Button loginButton = findViewById(R.id.loginButton);

        registerButton.setOnClickListener(v ->
                startActivity(new Intent(this, PhoneAuthActivity.class)));

        loginButton.setOnClickListener(v ->
                startActivity(new Intent(this, LoginActivity.class)));
    }
}
