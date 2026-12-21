# ChatApp

**ChatApp** is an Android messaging application built with Java and XML. The project aims to provide a simple platform for user registration, account management, and real-time communication.

The application is being developed as a practical Android software engineering project.

## Technologies

- **Language:** Java
- **UI:** XML
- **Development Environment:** Android Studio
- **Backend:** Firebase
- **Authentication:** Firebase Phone Authentication
- **Database:** Cloud Firestore
- **Build System:** Gradle

## Features

The application is being developed incrementally. Current and planned functionality includes:

- Phone number verification.
- User registration and account setup.
- User profiles.
- User login and account management.
- Contact discovery.
- One-to-one conversations.
- Real-time messaging.
- Group conversations (planned).

Features are subject to ongoing development and testing.

## Project Structure

```text
ChatApp/
├── app/
│   ├── src/
│   │   └── main/
│   │       ├── java/
│   │       │   └── com/example/chatapp/
│   │       ├── res/
│   │       └── AndroidManifest.xml
│   └── google-services.json
├── gradle/
├── build.gradle
├── settings.gradle
└── README.md
```

## Requirements

- Android Studio
- Android SDK
- JDK 21
- A configured Firebase project
- An Android emulator or physical Android device

## Setup

1. Clone the repository:

```bash
git clone https://github.com/gammo1/ChatApp.git
```

2. Open the project in Android Studio.

3. Configure Firebase:
   - Create or select a Firebase project.
   - Register an Android application using the package name `com.example.chatapp`.
   - Enable Phone Authentication.
   - Create a Cloud Firestore database.
   - Add your Firebase configuration file as `app/google-services.json`.

4. Build and run the application using Android Studio.

Alternatively, build from the project directory:

```powershell
.\gradlew assembleDebug
```

## Firebase Configuration and Security

Firebase configuration is required for authentication and database functionality.

**Important security considerations:**

- Never commit private credentials, service-account keys, or other secrets.
- Do not use unrestricted Firestore rules in a public or production application.
- Database access should be restricted using authenticated user identities and appropriate authorization rules.
- User credentials and private information must be handled securely.

For development, use test accounts and non-sensitive data. Review and secure Firebase Authentication and Firestore rules before deploying the application.

## Development Status

ChatApp is an actively developed project. Features are implemented and tested progressively, with further improvements planned for usability, security, and reliability.

