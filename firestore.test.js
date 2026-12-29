const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_host_123";
const BOB_UID = "bob_member_456";
const CHARLIE_UID = "charlie_outsider_789";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(msAgo = 5000) {
  return new Date(Date.now() - msAgo);
}

function validRoomPayload(overrides = {}) {
  const now = pastDate(5000);
  return {
    hostId: ALICE_UID,
    hostName: "Alice",
    title: "Gece Sinema Gecesi",
    description: "Birlikte film ve YouTube izliyoruz",
    roomCode: "SNK482",
    visibility: "PUBLIC",
    controlMode: "EVERYONE",
    sourceType: "YOUTUBE",
    mediaUrl: "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
    mediaTitle: "Örnek Video",
    youtubeId: "dQw4w9WgXcQ",
    playing: false,
    positionMs: 0,
    durationMs: 212000,
    playbackRate: 1.0,
    syncNonce: 1,
    updatedByUid: ALICE_UID,
    updatedByName: "Alice",
    memberUids: [ALICE_UID],
    memberCount: 1,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("rooms").where("visibility", "==", "PUBLIC").get());
  await assertFails(unauthDb.collection("rooms").doc("room_1").set(validRoomPayload()));
  await assertFails(unauthDb.collection("room_codes").doc("SNK482").get());
});

test("Users profile isolation: owner CRUD succeeds, cross-user denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      roomsJoinedCount: 1,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice Yılmaz",
      updatedAt: pastDate(1000),
    })
  );

  // Reject extra @DocumentId id field
  await assertFails(
    aliceDb.collection("users").doc("other_doc").set({
      id: "other_doc",
      userId: ALICE_UID,
      displayName: "Bad",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject cross-user read and write
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).update({ displayName: "Hijack", updatedAt: pastDate(1000) }));

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Future",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Public room creation, atomic code lookup, discovery, and unfiltered list denial", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate(5000);

  const batch = aliceDb.batch();
  batch.set(aliceDb.collection("rooms").doc("room_pub_1"), validRoomPayload());
  batch.set(aliceDb.collection("room_codes").doc("SNK482"), {
    roomId: "room_pub_1",
    hostId: ALICE_UID,
    title: "Gece Sinema Gecesi",
    visibility: "PUBLIC",
    createdAt: now,
  });
  await assertSucceeds(batch.commit());

  // Point lookup by code works, list scraping fails
  await assertSucceeds(bobDb.collection("room_codes").doc("SNK482").get());
  await assertFails(bobDb.collection("room_codes").get());

  // Aligned queries succeed
  await assertSucceeds(bobDb.collection("rooms").where("visibility", "==", "PUBLIC").get());
  await assertSucceeds(aliceDb.collection("rooms").where("memberUids", "array-contains", ALICE_UID).get());

  // Unfiltered room list fails
  await assertFails(bobDb.collection("rooms").get());
});

test("Private room isolation, join flow, playback control modes, and leave flow", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = pastDate(8000);

  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_priv_1").set(
      validRoomPayload({
        visibility: "PRIVATE",
        controlMode: "HOST_ONLY",
        roomCode: "PRV999",
      })
    )
  );

  // Outsider cannot read private room
  await assertFails(charlieDb.collection("rooms").doc("room_priv_1").get());

  // Bob joins room
  await assertSucceeds(
    bobDb.collection("rooms").doc("room_priv_1").update({
      memberUids: [ALICE_UID, BOB_UID],
      memberCount: 2,
      updatedAt: pastDate(3000),
    })
  );

  // Now Bob can read private room
  await assertSucceeds(bobDb.collection("rooms").doc("room_priv_1").get());

  // HOST_ONLY mode: Bob cannot control playback
  await assertFails(
    bobDb.collection("rooms").doc("room_priv_1").update({
      playing: true,
      positionMs: 12000,
      syncNonce: 2,
      updatedByUid: BOB_UID,
      updatedByName: "Bob",
      updatedAt: pastDate(2000),
    })
  );

  // Host switches controlMode to EVERYONE
  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_priv_1").update({
      controlMode: "EVERYONE",
      updatedAt: pastDate(1500),
    })
  );

  // Now Bob CAN control playback
  await assertSucceeds(
    bobDb.collection("rooms").doc("room_priv_1").update({
      playing: true,
      positionMs: 12000,
      syncNonce: 2,
      updatedByUid: BOB_UID,
      updatedByName: "Bob",
      updatedAt: pastDate(1000),
    })
  );

  // Shadow update with ghost field fails
  await assertFails(
    bobDb.collection("rooms").doc("room_priv_1").update({
      playing: false,
      ghostField: true,
      updatedByUid: BOB_UID,
      updatedByName: "Bob",
      updatedAt: pastDate(500),
    })
  );

  // Immutable field mutation fails
  await assertFails(
    aliceDb.collection("rooms").doc("room_priv_1").update({
      visibility: "PUBLIC",
      updatedAt: pastDate(500),
    })
  );

  // Host cannot leave; member Bob can leave
  await assertFails(
    aliceDb.collection("rooms").doc("room_priv_1").update({
      memberUids: [BOB_UID],
      memberCount: 1,
      updatedAt: pastDate(400),
    })
  );
  await assertSucceeds(
    bobDb.collection("rooms").doc("room_priv_1").update({
      memberUids: [ALICE_UID],
      memberCount: 1,
      updatedAt: pastDate(400),
    })
  );
});

test("Messages, queue, and member subcollections enforce membership and query parity", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_chat_1").set(
      validRoomPayload({
        visibility: "PUBLIC",
        controlMode: "EVERYONE",
        memberUids: [ALICE_UID],
        memberCount: 1,
      })
    )
  );

  // Non-member Charlie cannot send message even in public room
  await assertFails(
    charlieDb.collection("rooms").doc("room_chat_1").collection("messages").doc("msg_bad").set({
      roomId: "room_chat_1",
      senderId: CHARLIE_UID,
      senderName: "Charlie",
      text: "Üye olmadan mesaj",
      kind: "CHAT",
      videoTimeMs: 0,
      visibility: "PUBLIC",
      memberUids: [ALICE_UID],
      createdAt: now,
    })
  );

  // Alice sends chat message
  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_chat_1").collection("messages").doc("msg_1").set({
      roomId: "room_chat_1",
      senderId: ALICE_UID,
      senderName: "Alice",
      text: "Herkese selam, başlıyoruz!",
      kind: "CHAT",
      videoTimeMs: 5000,
      visibility: "PUBLIC",
      memberUids: [ALICE_UID],
      createdAt: now,
    })
  );

  // Public room chat query succeeds for Bob after joining
  await assertSucceeds(
    bobDb.collection("rooms").doc("room_chat_1").update({
      memberUids: [ALICE_UID, BOB_UID],
      memberCount: 2,
      updatedAt: pastDate(3000),
    })
  );
  await assertSucceeds(
    bobDb.collection("rooms").doc("room_chat_1").collection("messages").where("visibility", "==", "PUBLIC").get()
  );
  await assertFails(
    bobDb.collection("rooms").doc("room_chat_1").collection("messages").get()
  );

  // Queue item create + list
  await assertSucceeds(
    bobDb.collection("rooms").doc("room_chat_1").collection("queue").doc("q_1").set({
      roomId: "room_chat_1",
      addedByUid: BOB_UID,
      addedByName: "Bob",
      title: "Big Buck Bunny",
      url: "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
      sourceType: "DIRECT",
      visibility: "PUBLIC",
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: pastDate(2000),
    })
  );
  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_chat_1").collection("queue").where("visibility", "==", "PUBLIC").get()
  );

  // Member doc creation (role enforcement)
  await assertFails(
    bobDb.collection("rooms").doc("room_chat_1").collection("members").doc(BOB_UID).set({
      roomId: "room_chat_1",
      userId: BOB_UID,
      displayName: "Bob",
      role: "HOST",
      visibility: "PUBLIC",
      memberUids: [ALICE_UID, BOB_UID],
      joinedAt: pastDate(2000),
      lastSeenAt: pastDate(2000),
    })
  );
  await assertSucceeds(
    bobDb.collection("rooms").doc("room_chat_1").collection("members").doc(BOB_UID).set({
      roomId: "room_chat_1",
      userId: BOB_UID,
      displayName: "Bob",
      role: "MEMBER",
      visibility: "PUBLIC",
      memberUids: [ALICE_UID, BOB_UID],
      joinedAt: pastDate(2000),
      lastSeenAt: pastDate(2000),
    })
  );
  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_chat_1").collection("members").where("visibility", "==", "PUBLIC").get()
  );
});

test("Friend codes lookup: point get succeeds, list denied, owner-only update", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("friend_codes").doc("FRD123").set({
      userId: ALICE_UID,
      displayName: "Alice",
      createdAt: now,
    })
  );

  await assertSucceeds(bobDb.collection("friend_codes").doc("FRD123").get());
  await assertFails(bobDb.collection("friend_codes").get());
  await assertFails(bobDb.collection("friend_codes").doc("FRD123").update({ displayName: "Hack" }));
  await assertSucceeds(aliceDb.collection("friend_codes").doc("FRD123").update({ displayName: "Alice K." }));
});

test("Friendships lifecycle: send request, outsider denied, recipient accepts, delete", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = pastDate(5000);
  const pairId = `${ALICE_UID}_${BOB_UID}`;

  await assertSucceeds(
    aliceDb.collection("friendships").doc(pairId).set({
      memberUids: [ALICE_UID, BOB_UID],
      requesterId: ALICE_UID,
      requesterName: "Alice",
      recipientId: BOB_UID,
      recipientName: "Bob",
      status: "PENDING",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Outsider cannot read or list
  await assertFails(charlieDb.collection("friendships").doc(pairId).get());
  await assertFails(charlieDb.collection("friendships").get());

  // Aligned list queries succeed
  await assertSucceeds(aliceDb.collection("friendships").where("memberUids", "array-contains", ALICE_UID).get());
  await assertSucceeds(bobDb.collection("friendships").where("memberUids", "array-contains", BOB_UID).get());

  // Requester cannot self-accept
  await assertFails(
    aliceDb.collection("friendships").doc(pairId).update({
      status: "ACCEPTED",
      updatedAt: pastDate(1000),
    })
  );

  // Recipient can accept
  await assertSucceeds(
    bobDb.collection("friendships").doc(pairId).update({
      status: "ACCEPTED",
      updatedAt: pastDate(1000),
    })
  );

  // Either member can remove friendship
  await assertSucceeds(aliceDb.collection("friendships").doc(pairId).delete());
});

test("Room invites: sender creates, recipient lists and dismisses, outsider denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("room_invites").doc("inv_1").set({
      senderId: ALICE_UID,
      senderName: "Alice",
      recipientId: BOB_UID,
      roomId: "room_1",
      roomTitle: "Film Gecesi",
      roomCode: "SNK482",
      status: "PENDING",
      createdAt: now,
    })
  );

  // Outsider denied
  await assertFails(charlieDb.collection("room_invites").doc("inv_1").get());
  await assertFails(charlieDb.collection("room_invites").get());

  // Recipient lists aligned query & dismisses
  await assertSucceeds(bobDb.collection("room_invites").where("recipientId", "==", BOB_UID).get());
  await assertSucceeds(bobDb.collection("room_invites").doc("inv_1").update({ status: "DISMISSED" }));
  await assertSucceeds(bobDb.collection("room_invites").doc("inv_1").delete());
});

