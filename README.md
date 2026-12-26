

# Message actions and notifications

Long-press a message in a private or group chat to open its actions. Everyone can
forward or hide a message for themselves. The sender can also edit it or delete
it for everyone. Deleted messages leave a placeholder for other participants.

## Firebase Cloud Messaging

The Android app registers its FCM token under
`profiles/{username}/devices/{installationId}` after login. The
`notifyNewMessage` Cloud Function sends a data message to the other participants
when a message document is created. Android displays it through the Chat
messages notification channel. Users must allow notifications on Android 13
and newer. The app's notification setting can disable delivery on that device.

To deploy the function to the Firebase project used by `app/google-services.json`,
install Node.js 22 and the Firebase CLI, then run these commands from the
project root.

```sh
npm --prefix functions install
firebase login
firebase deploy --only functions:notifyNewMessage --project YOUR_FIREBASE_PROJECT_ID
```

Cloud Functions deployment requires a Firebase project with billing enabled.
FCM must be available in the project and on the receiving Android device.
The app's Firestore access must allow its existing profile/device writes and
message operations. The function must be deployed before background push
notifications can be delivered.

Presence is refreshed every 20 seconds while the chat activity is visible and
connected. A remote presence expires after 60 seconds without a refresh, so
an abrupt disconnect or process termination can take up to a minute to appear
as “Last seen recently.”
