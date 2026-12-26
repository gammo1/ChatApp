const { onDocumentCreated } = require("firebase-functions/v2/firestore");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp();

exports.notifyNewMessage = onDocumentCreated(
  "conversations/{conversationId}/messages/{messageId}",
  async (event) => {
    const message = event.data && event.data.data();
    if (!message || (!message.text && !message.photoUrl) || !message.senderUsernameLower) return;
    const db = getFirestore();
    const conversation = await db.doc(`conversations/${event.params.conversationId}`).get();
    const members = conversation.get("participants");
    if (!Array.isArray(members)) return;
    const body = Array.from(String(message.photoUrl ? "Photo" : message.text)).slice(0, 180).join("");
    for (const recipient of new Set(members)) {
      if (recipient === message.senderUsernameLower) continue;
      const devices = await db.collection(`profiles/${recipient}/devices`).get();
      const tokens = [...new Set(devices.docs
        .map((device) => device.data())
        .filter((device) => device.enabled !== false && typeof device.token === "string")
        .map((device) => device.token))];
      const title = String(conversation.get("type") === "group"
        ? conversation.get("title") || "Group message"
        : message.senderUsername || "New message").slice(0, 80);
      for (let offset = 0; offset < tokens.length; offset += 500) {
        const result = await getMessaging().sendEachForMulticast({
          tokens: tokens.slice(offset, offset + 500),
          data: {
            recipient,
            title,
            body,
            conversation_id: event.params.conversationId,
            message_id: event.params.messageId,
          },
          android: { priority: "high" },
        });
        const failures = result.responses.filter((response) => !response.success);
        if (failures.length) {
          console.warn("Some chat notifications could not be delivered", failures.length);
        }
      }
    }
  }
);
