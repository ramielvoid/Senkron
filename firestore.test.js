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
const DAVE_UID = "dave_member_000";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(msAgo = 5000) {
  return new Date(Date.now() - msAgo);
}

function validPrivateRoomPayload(overrides = {}) {
  const now = pastDate(5000);
  return {
    hostId: ALICE_UID,
    hostName: "Alice",
    title: "Gece Sinema Gecesi",
    description: "Birlikte film ve YouTube izliyoruz",
    roomCode: "SNK482",
    visibility: "PRIVATE",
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
    moderatorIds: [],
    mutedUserIds: [],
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
  await assertFails(unauthDb.collection("rooms").where("visibility", "==", "PRIVATE").get());
  await assertFails(unauthDb.collection("rooms").doc("room_1").set(validPrivateRoomPayload()));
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

  await assertFails(
    aliceDb.collection("users").doc("other_doc").set({
      id: "other_doc",
      userId: ALICE_UID,
      displayName: "Bad",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).update({ displayName: "Hijack", updatedAt: pastDate(1000) }));

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Future",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Public rooms are denied; private room creation and point code lookup succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate(5000);

  // Creating a PUBLIC room must fail
  await assertFails(
    aliceDb.collection("rooms").doc("room_pub_bad").set(validPrivateRoomPayload({ visibility: "PUBLIC" }))
  );

  // Atomic private room + room_code creation succeeds
  const batch = aliceDb.batch();
  batch.set(aliceDb.collection("rooms").doc("room_priv_1"), validPrivateRoomPayload());
  batch.set(aliceDb.collection("room_codes").doc("SNK482"), {
    roomId: "room_priv_1",
    hostId: ALICE_UID,
    title: "Gece Sinema Gecesi",
    visibility: "PRIVATE",
    createdAt: now,
  });
  await assertSucceeds(batch.commit());

  // Point lookup by code works, list scraping fails
  await assertSucceeds(bobDb.collection("room_codes").doc("SNK482").get());
  await assertFails(bobDb.collection("room_codes").get());

  // Discovery query & unfiltered room list fail
  await assertFails(bobDb.collection("rooms").where("visibility", "==", "PUBLIC").get());
  await assertFails(bobDb.collection("rooms").get());

  // Member query succeeds
  await assertSucceeds(aliceDb.collection("rooms").where("memberUids", "array-contains", ALICE_UID).get());
});

test("Private room moderation: host promotes moderator, playback control, mute/unmute, kick, and message delete", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const daveDb = testEnv.authenticatedContext(DAVE_UID).firestore();

  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_mod_1").set(
      validPrivateRoomPayload({
        roomCode: "MOD123",
      })
    )
  );
  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_mod_1").collection("members").doc(ALICE_UID).set({
      roomId: "room_mod_1",
      userId: ALICE_UID,
      displayName: "Alice",
      role: "HOST",
      visibility: "PRIVATE",
      memberUids: [ALICE_UID],
      joinedAt: pastDate(5000),
      lastSeenAt: pastDate(5000),
    })
  );

  // Outsider Charlie cannot read private room
  await assertFails(charlieDb.collection("rooms").doc("room_mod_1").get());

  // Bob and Dave join via code
  await assertSucceeds(
    bobDb.collection("rooms").doc("room_mod_1").update({
      memberUids: [ALICE_UID, BOB_UID],
      memberCount: 2,
      updatedAt: pastDate(4000),
    })
  );
  await assertSucceeds(
    bobDb.collection("rooms").doc("room_mod_1").collection("members").doc(BOB_UID).set({
      roomId: "room_mod_1",
      userId: BOB_UID,
      displayName: "Bob",
      role: "MEMBER",
      visibility: "PRIVATE",
      memberUids: [ALICE_UID, BOB_UID],
      joinedAt: pastDate(4000),
      lastSeenAt: pastDate(4000),
    })
  );

  await assertSucceeds(
    daveDb.collection("rooms").doc("room_mod_1").update({
      memberUids: [ALICE_UID, BOB_UID, DAVE_UID],
      memberCount: 3,
      updatedAt: pastDate(3500),
    })
  );
  await assertSucceeds(
    daveDb.collection("rooms").doc("room_mod_1").collection("members").doc(DAVE_UID).set({
      roomId: "room_mod_1",
      userId: DAVE_UID,
      displayName: "Dave",
      role: "MEMBER",
      visibility: "PRIVATE",
      memberUids: [ALICE_UID, BOB_UID, DAVE_UID],
      joinedAt: pastDate(3500),
      lastSeenAt: pastDate(3500),
    })
  );

  // Dave (regular MEMBER) can list members & messages because room membership is verified on parent
  await assertSucceeds(daveDb.collection("rooms").doc("room_mod_1").collection("members").get());

  // Regular member Bob cannot control playback
  await assertFails(
    bobDb.collection("rooms").doc("room_mod_1").update({
      playing: true,
      positionMs: 12000,
      syncNonce: 2,
      updatedByUid: BOB_UID,
      updatedByName: "Bob",
      updatedAt: pastDate(3000),
    })
  );

  // Regular member Bob cannot promote himself or mute Dave
  await assertFails(
    bobDb.collection("rooms").doc("room_mod_1").update({
      moderatorIds: [BOB_UID],
      updatedAt: pastDate(3000),
    })
  );
  await assertFails(
    bobDb.collection("rooms").doc("room_mod_1").update({
      mutedUserIds: [DAVE_UID],
      updatedAt: pastDate(3000),
    })
  );

  // Host Alice promotes Bob to MODERATOR
  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_mod_1").update({
      moderatorIds: [BOB_UID],
      updatedAt: pastDate(2500),
    })
  );
  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_mod_1").collection("members").doc(BOB_UID).update({
      role: "MODERATOR",
    })
  );

  // Now Moderator Bob CAN control playback
  await assertSucceeds(
    bobDb.collection("rooms").doc("room_mod_1").update({
      playing: true,
      positionMs: 12000,
      syncNonce: 2,
      updatedByUid: BOB_UID,
      updatedByName: "Bob",
      updatedAt: pastDate(2000),
    })
  );

  // Dave sends a chat message, then Moderator Bob deletes Dave's message
  await assertSucceeds(
    daveDb.collection("rooms").doc("room_mod_1").collection("messages").doc("msg_dave").set({
      roomId: "room_mod_1",
      senderId: DAVE_UID,
      senderName: "Dave",
      text: "Selam!",
      kind: "CHAT",
      videoTimeMs: 0,
      visibility: "PRIVATE",
      memberUids: [ALICE_UID, BOB_UID, DAVE_UID],
      createdAt: pastDate(1900),
    })
  );
  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_mod_1").collection("messages").doc("msg_alice").set({
      roomId: "room_mod_1",
      senderId: ALICE_UID,
      senderName: "Alice",
      text: "Hoş geldiniz!",
      kind: "CHAT",
      videoTimeMs: 0,
      visibility: "PRIVATE",
      memberUids: [ALICE_UID, BOB_UID, DAVE_UID],
      createdAt: pastDate(1850),
    })
  );
  await assertSucceeds(
    bobDb.collection("rooms").doc("room_mod_1").collection("messages").doc("msg_dave").delete()
  );
  // Moderator Bob CANNOT delete Host Alice's message
  await assertFails(
    bobDb.collection("rooms").doc("room_mod_1").collection("messages").doc("msg_alice").delete()
  );

  // Moderator Bob mutes Dave
  await assertSucceeds(
    bobDb.collection("rooms").doc("room_mod_1").update({
      mutedUserIds: [DAVE_UID],
      updatedAt: pastDate(1500),
    })
  );

  // Muted Dave cannot send CHAT or REACTION
  await assertFails(
    daveDb.collection("rooms").doc("room_mod_1").collection("messages").doc("msg_muted").set({
      roomId: "room_mod_1",
      senderId: DAVE_UID,
      senderName: "Dave",
      text: "Susturuldum mu?",
      kind: "CHAT",
      videoTimeMs: 0,
      visibility: "PRIVATE",
      memberUids: [ALICE_UID, BOB_UID, DAVE_UID],
      createdAt: pastDate(1400),
    })
  );
  await assertFails(
    daveDb.collection("rooms").doc("room_mod_1").collection("messages").doc("react_muted").set({
      roomId: "room_mod_1",
      senderId: DAVE_UID,
      senderName: "Dave",
      text: "🔥",
      kind: "REACTION",
      videoTimeMs: 0,
      visibility: "PRIVATE",
      memberUids: [ALICE_UID, BOB_UID, DAVE_UID],
      createdAt: pastDate(1400),
    })
  );

  // Moderator Bob CANNOT mute Host Alice or kick Host Alice
  await assertFails(
    bobDb.collection("rooms").doc("room_mod_1").update({
      mutedUserIds: [ALICE_UID, DAVE_UID],
      updatedAt: pastDate(1300),
    })
  );
  await assertFails(
    bobDb.collection("rooms").doc("room_mod_1").update({
      memberUids: [BOB_UID, DAVE_UID],
      memberCount: 2,
      updatedAt: pastDate(1300),
    })
  );

  // Moderator Bob kicks Dave
  await assertSucceeds(
    bobDb.collection("rooms").doc("room_mod_1").update({
      memberUids: [ALICE_UID, BOB_UID],
      memberCount: 2,
      mutedUserIds: [],
      updatedAt: pastDate(1200),
    })
  );
  await assertSucceeds(
    bobDb.collection("rooms").doc("room_mod_1").collection("members").doc(DAVE_UID).delete()
  );

  // Kicked Dave can no longer read the room or its messages
  await assertFails(daveDb.collection("rooms").doc("room_mod_1").get());
  await assertFails(daveDb.collection("rooms").doc("room_mod_1").collection("messages").get());

  // Moderator Bob can leave cleanly (removing self from memberUids and moderatorIds)
  await assertSucceeds(
    bobDb.collection("rooms").doc("room_mod_1").update({
      memberUids: [ALICE_UID],
      memberCount: 1,
      moderatorIds: [],
      updatedAt: pastDate(1000),
    })
  );
});

test("Queue items enforce room membership and moderator/owner deletion", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();

  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_q_1").set(
      validPrivateRoomPayload({
        memberUids: [ALICE_UID],
        memberCount: 1,
      })
    )
  );

  await assertSucceeds(
    bobDb.collection("rooms").doc("room_q_1").update({
      memberUids: [ALICE_UID, BOB_UID],
      memberCount: 2,
      updatedAt: pastDate(3000),
    })
  );

  await assertSucceeds(
    bobDb.collection("rooms").doc("room_q_1").collection("queue").doc("q_1").set({
      roomId: "room_q_1",
      addedByUid: BOB_UID,
      addedByName: "Bob",
      title: "Big Buck Bunny",
      url: "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
      sourceType: "DIRECT",
      visibility: "PRIVATE",
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: pastDate(2000),
    })
  );

  await assertSucceeds(aliceDb.collection("rooms").doc("room_q_1").collection("queue").get());
  await assertFails(charlieDb.collection("rooms").doc("room_q_1").collection("queue").get());
  await assertSucceeds(aliceDb.collection("rooms").doc("room_q_1").collection("queue").doc("q_1").delete());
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

  await assertFails(charlieDb.collection("friendships").doc(pairId).get());
  await assertFails(charlieDb.collection("friendships").get());

  await assertSucceeds(aliceDb.collection("friendships").where("memberUids", "array-contains", ALICE_UID).get());
  await assertSucceeds(bobDb.collection("friendships").where("memberUids", "array-contains", BOB_UID).get());

  await assertFails(
    aliceDb.collection("friendships").doc(pairId).update({
      status: "ACCEPTED",
      updatedAt: pastDate(1000),
    })
  );

  await assertSucceeds(
    bobDb.collection("friendships").doc(pairId).update({
      status: "ACCEPTED",
      updatedAt: pastDate(1000),
    })
  );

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

  await assertFails(charlieDb.collection("room_invites").doc("inv_1").get());
  await assertFails(charlieDb.collection("room_invites").get());

  await assertSucceeds(bobDb.collection("room_invites").where("recipientId", "==", BOB_UID).get());
  await assertSucceeds(bobDb.collection("room_invites").doc("inv_1").update({ status: "DISMISSED" }));
  await assertSucceeds(bobDb.collection("room_invites").doc("inv_1").delete());
});

test("Personal test bot friend: owner-only creation, auto-join, mute block, kick, and cross-user denial", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const botUid = `testbot_${ALICE_UID}`;
  const pairId = `${ALICE_UID}_${botUid}`;
  const now = pastDate(5000);

  // Alice queries existing friendships first (exact Kotlin ensureTestBotFriend flow) then creates accepted testbot friendship
  await assertSucceeds(
    aliceDb.collection("friendships").where("memberUids", "array-contains", ALICE_UID).get()
  );
  await assertSucceeds(
    aliceDb.collection("friendships").doc(pairId).set({
      memberUids: [ALICE_UID, botUid],
      requesterId: botUid,
      requesterName: "Test Bot",
      recipientId: ALICE_UID,
      recipientName: "Alice",
      status: "ACCEPTED",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("friendships").where("memberUids", "array-contains", ALICE_UID).get()
  );

  // Bob cannot hijack Alice's testbot friendship
  await assertFails(
    bobDb.collection("friendships").doc(`bob_${botUid}`).set({
      memberUids: [BOB_UID, botUid],
      requesterId: botUid,
      requesterName: "Test Bot",
      recipientId: BOB_UID,
      recipientName: "Bob",
      status: "ACCEPTED",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice creates a room and invites her testbot (auto-joins)
  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_bot_1").set(validPrivateRoomPayload({ roomCode: "BOT123" }))
  );
  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_bot_1").update({
      memberUids: [ALICE_UID, botUid],
      memberCount: 2,
      updatedAt: pastDate(4000),
    })
  );
  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_bot_1").collection("members").doc(botUid).set({
      roomId: "room_bot_1",
      userId: botUid,
      displayName: "Test Bot",
      role: "MEMBER",
      visibility: "PRIVATE",
      memberUids: [ALICE_UID, botUid],
      joinedAt: pastDate(4000),
      lastSeenAt: pastDate(4000),
    })
  );

  // Test bot sends a greeting chat message
  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_bot_1").collection("messages").doc("bot_msg_1").set({
      roomId: "room_bot_1",
      senderId: botUid,
      senderName: "Test Bot",
      text: "Selam! Moderasyonu test etmeye hazırım.",
      kind: "CHAT",
      videoTimeMs: 0,
      visibility: "PRIVATE",
      memberUids: [ALICE_UID, botUid],
      createdAt: pastDate(3500),
    })
  );

  // Alice mutes Test Bot -> bot's CHAT message is denied by rules
  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_bot_1").update({
      mutedUserIds: [botUid],
      updatedAt: pastDate(3000),
    })
  );
  await assertFails(
    aliceDb.collection("rooms").doc("room_bot_1").collection("messages").doc("bot_msg_muted").set({
      roomId: "room_bot_1",
      senderId: botUid,
      senderName: "Test Bot",
      text: "Bu gitmemeli",
      kind: "CHAT",
      videoTimeMs: 0,
      visibility: "PRIVATE",
      memberUids: [ALICE_UID, botUid],
      createdAt: pastDate(2500),
    })
  );

  // Alice kicks Test Bot and removes Test Bot friendship
  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_bot_1").update({
      memberUids: [ALICE_UID],
      memberCount: 1,
      mutedUserIds: [],
      updatedAt: pastDate(2000),
    })
  );
  await assertSucceeds(
    aliceDb.collection("rooms").doc("room_bot_1").collection("members").doc(botUid).delete()
  );
  await assertSucceeds(aliceDb.collection("friendships").doc(pairId).delete());
});
