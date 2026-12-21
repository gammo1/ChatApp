# ChatApp

An educational Android messaging app written in **Java** that uses the **Firebase Spark (free) plan** — no paid subscription or SMS billing required.

## Features

- **Splash screen** (`SplashActivity`) — checks saved session state and routes to the home screen or welcome screen.
- **Registration flow** (`WelcomeActivity` → `PhoneAuthActivity` → `RegistrationActivity`):
  - Verifies the user's phone number using Firebase Phone Authentication (test phone numbers + 6-digit OTP codes, free on Spark plan).
  - Supports Ethiopian phone formats (`09...`, `07...`, `9...`, `7...`, `251...`, and `+251...`) normalized to E.164.
  - After verification, checks if the phone is already registered. New users create a unique **username** and **password** (stored with a random salt and `PBKDF2WithHmacSHA256` hash in Firestore).
- **Username & password login** (`LoginActivity`):
  - Returning users sign in with their username and password without needing SMS OTP each time.
- **Real-time chats** (`MainActivity`):
  - Live conversation list synced with Cloud Firestore (`addSnapshotListener`).
  - Live search across conversations.
  - **Contacts** tab showing other registered users — tap any user to open a private chat.
  - **+ New** conversation screen supporting both **private** (1-on-1) and **group** chats (with optional group name).
  - **Conversation** screen with outgoing/incoming bubbles, sender labels in groups, timestamps, and auto-scroll.
  - **Profile** tab synced to Firestore (`displayName` and `status`) with **Log out**.

## Free Firebase Setup (Spark Plan)

1. **Create a Firebase project** on the free **Spark** plan in the [Firebase Console](https://console.firebase.google.com/).
2. **Add an Android app** with package name `com.example.chatapp`.
3. Download **`google-services.json`** and place it in:
   ```text
   app/google-services.json
   ```
   *(This file is listed in `.gitignore` so it is never committed to GitHub.)*
4. **Enable Phone Authentication with test numbers (free, no SMS charges):**
   - Go to **Authentication → Sign-in method → Phone** and enable it.
   - Under **Phone numbers for testing**, add your test phone numbers (e.g. `+251911000001`, `+251911000002`) with 6-digit codes (e.g. `123456`).
5. **Create a Cloud Firestore database:**
   - Go to **Firestore Database → Create database** (free Spark tier).
   - Open the **Rules** tab and publish the rules below.

### Firestore Security Rules

```javascript
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    // Auth credentials (username lookup only — collection listing is disabled)
    match /users/{usernameLower} {
      allow get: if true;
      allow list: if false;
      allow create: if request.auth != null
                    && request.resource.data.uid == request.auth.uid;
      allow update, delete: if request.auth != null
                            && resource.data.uid == request.auth.uid;
    }

    // Maps a verified Firebase Phone Auth UID to a registered username
    match /phone_users/{uid} {
      allow get, create: if request.auth != null && request.auth.uid == uid;
      allow list, update, delete: if false;
    }

    // Public user directory (no password hashes or phone numbers)
    match /profiles/{usernameLower} {
      allow read, create, update: if true;
      allow delete: if false;
    }

    // Private & group conversations
    match /conversations/{conversationId} {
      allow read, create, update: if true;
      allow delete: if false;

      match /messages/{messageId} {
        allow read, create: if true;
        allow update, delete: if false;
      }
    }
  }
}
```

> **Educational vs. production note:** Returning users log in with a username/password verified directly against `users/{usernameLower}` (no paid backend or extra auth providers required), so `FirebaseAuth.getCurrentUser()` may be `null` after logging out and logging back in. Because of that, the rules above keep `profiles`, `conversations`, and `messages` accessible for educational testing. For a real production app, use Firebase Auth's built-in Email/Password provider or a server/Cloud Function to issue custom tokens, and require `request.auth != null` with participant checks on all collections.

## Firestore Data Model

- `users/{usernameLower}` — `{ uid, username, usernameLower, phone, passwordSalt, passwordHash, createdAt }`
- `phone_users/{uid}` — `{ username, usernameLower, phone, createdAt }`
- `profiles/{usernameLower}` — `{ uid, username, usernameLower, displayName, status, updatedAt }`
- `conversations/{conversationId}` — `{ type, title, participants, participantNames, lastMessage, lastMessageSender, lastMessageAt, createdAt }`
  - Private chat IDs are deterministic: `private_<userA>__<userB>` (sorted alphabetically).
- `conversations/{conversationId}/messages/{messageId}` — `{ senderUsername, senderUsernameLower, text, createdAt }`

## Tech Stack

- **Language:** Java 11
- **Android SDK:** `minSdk = 26` (Android 8.0+), `compileSdk = 35`, `targetSdk = 35`
- **UI:** XML Views, Material 3 (`Theme.Material3.DayNight.NoActionBar`)
- **Backend:** Firebase Authentication (Phone Auth test numbers) & Cloud Firestore

## Build & Run

1. Open the project in **Android Studio**.
2. Add your `app/google-services.json`.
3. Sync Gradle and run on an emulator or Android 8.0+ device.
4. Register two test phone numbers to test contacts, private chats, group chats, and username/password login/logout.
