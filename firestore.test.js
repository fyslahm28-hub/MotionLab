const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_001";
const BOB_UID = "bob_uid_002";
const ADMIN_UID = "admin_uid_999";
const ADMIN_EMAIL = "fyslahm28@gmail.com";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(offsetMs = 5000) {
  return new Date(Date.now() - offsetMs);
}

function validFreeUserProfile(uid, email = "alice@example.com") {
  const now = pastDate(5000);
  return {
    userId: uid,
    email,
    displayName: "Alice Creator",
    role: "user",
    tier: "FREE",
    active: true,
    suspended: false,
    licenseKey: "",
    maxDevices: 2,
    exportCountMonth: 0,
    exportMonthlyLimit: 10,
    expiryDate: "2099-12-31",
    permissions: ["AI_VIDEO_CREATION", "SRT_STUDIO", "VOICE_CLONING"],
    createdAt: now,
    updatedAt: now,
  };
}

function validProjectPayload(uid) {
  const now = pastDate(5000);
  return {
    userId: uid,
    title: "MotionLab Demo Reel",
    description: "Autonomous vertical video production",
    aspectRatio: "RATIO_16_9",
    resolution: "RES_1080P",
    fps: 30,
    durationMs: 15000,
    coverResName: "sample_scenic_mountain",
    activeEffect: "NONE",
    activeMask: "NONE",
    archived: false,
    versionCount: 1,
    clips: [
      {
        id: "clip_1",
        name: "Mountain Intro",
        durationMs: 5000,
        speed: 1.0,
        filter: "CINEMATIC",
      },
    ],
    audioTracks: [],
    subtitles: [
      {
        id: "sub_1",
        index: 1,
        startMs: 0,
        endMs: 3000,
        text: "Welcome to MOTIONLAB AI",
        speaker: "Narrator",
      },
    ],
    textOverlays: [],
    scenes: [],
    stickers: [],
    keyframes: [],
    createdAt: now,
    updatedAt: now,
  };
}

function validLicensePayload(code, createdBy = ADMIN_UID) {
  const now = pastDate(5000);
  return {
    code,
    tier: "PRO_CREATOR",
    active: true,
    maxDevices: 3,
    exportMonthlyLimit: 100,
    expiryDate: "2028-12-31",
    permissions: [
      "AI_VIDEO_CREATION",
      "VOICE_CLONING",
      "SRT_STUDIO",
      "AI_CODE_BRIDGE",
      "UHD_4K_EXPORT",
      "ADVANCED_EDITING",
    ],
    assignedUserId: "",
    assignedEmail: "",
    createdBy,
    createdAt: now,
    updatedAt: now,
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

// 1. Unauthenticated Denials
test("Unauthenticated users are denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("projects").get());
  await assertFails(unauthDb.collection("licenses").doc("MOTION-PRO-2026").get());
  await assertFails(unauthDb.collection("auditLogs").get());
  await assertFails(unauthDb.collection("admins").doc(ADMIN_UID).get());
});

// 2. User Profile Self-Registration & Role Escalation Prevention
test("User can self-create FREE profile but cannot escalate role or tier", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true })
    .firestore();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validFreeUserProfile(ALICE_UID))
  );

  // Reject creating admin role or PRO tier directly
  const escalated = { ...validFreeUserProfile(BOB_UID, "bob@example.com"), role: "admin" };
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: "bob@example.com", email_verified: true })
    .firestore();
  await assertFails(bobDb.collection("users").doc(BOB_UID).set(escalated));

  const forgedPro = { ...validFreeUserProfile(BOB_UID, "bob@example.com"), tier: "PRO_CREATOR" };
  await assertFails(bobDb.collection("users").doc(BOB_UID).set(forgedPro));

  // Owner can safely update displayName and increment exportCountMonth by 1
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice Studio",
      exportCountMonth: 1,
      updatedAt: pastDate(1000),
    })
  );

  // Owner cannot forge tier or role on update
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      role: "admin",
      updatedAt: pastDate(500),
    })
  );

  // Owner cannot mutate createdAt
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: pastDate(100),
      updatedAt: pastDate(100),
    })
  );
});

// 3. Cross-User Isolation on Projects, Versions, Assets, Exports
test("Owner can CRUD projects, versions, assets, exports; other users are denied", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: "bob@example.com", email_verified: true })
    .firestore();

  const projRef = aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_001");
  await assertSucceeds(projRef.set(validProjectPayload(ALICE_UID)));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("projects").get());

  // Partial update on project succeeds
  await assertSucceeds(
    projRef.update({
      title: "Updated Reel",
      versionCount: 2,
      updatedAt: pastDate(1000),
    })
  );

  // Reject extra @DocumentId 'id' field on fresh create
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("projects")
      .doc("proj_bad_id")
      .set({ ...validProjectPayload(ALICE_UID), id: "proj_bad_id" })
  );

  // Reject future timestamp tampering
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("projects")
      .doc("proj_future")
      .set({ ...validProjectPayload(ALICE_UID), createdAt: new Date(Date.now() + 60000) })
  );

  // Version snapshot create succeeds; update fails (immutable)
  const verRef = projRef.collection("versions").doc("ver_001");
  await assertSucceeds(
    verRef.set({
      userId: ALICE_UID,
      projectId: "proj_001",
      versionNumber: 1,
      description: "Initial save",
      clipCount: 1,
      durationMs: 15000,
      snapshotTitle: "MotionLab Demo Reel",
      clips: [{ id: "clip_1" }],
      audioTracks: [],
      subtitles: [],
      textOverlays: [],
      createdAt: pastDate(2000),
    })
  );
  await assertFails(verRef.update({ description: "Tampered" }));

  // Asset & Export create succeed
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("assets").doc("asset_001").set({
      userId: ALICE_UID,
      title: "Voiceover_BN.wav",
      assetType: "VOICEOVER",
      folder: "Voiceovers",
      format: "WAV",
      durationMs: 12000,
      sizeBytes: 512000,
      localUri: "file:///data/user/0/app/files/audio/vo.wav",
      mimeType: "audio/wav",
      createdAt: pastDate(2000),
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("exports").doc("exp_001").set({
      userId: ALICE_UID,
      projectId: "proj_001",
      projectTitle: "Updated Reel",
      fileName: "MotionLab_Updated_Reel.mp4",
      resolution: "1080P",
      fps: 30,
      burnInSubtitles: true,
      fileSizeBytes: 2450000,
      outputUri: "content://media/external/video/media/42",
      status: "COMPLETED",
      createdAt: pastDate(1000),
    })
  );

  // Cross-user isolation: Bob cannot read or mutate Alice's subcollections
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("projects").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_001").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_001").update({ title: "Hijacked" })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("assets").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("exports").get());
});

// 4. Admin License Issuance & Verified User Redemption
test("Admin manages licenses; user redeems valid license but cannot list or forge licenses", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true })
    .firestore();

  // Unverified email impersonating admin is denied
  const fakeAdminDb = testEnv
    .authenticatedContext("fake_admin", { email: ADMIN_EMAIL, email_verified: false })
    .firestore();
  await assertFails(
    fakeAdminDb.collection("licenses").doc("FAKE-KEY-123").set(validLicensePayload("FAKE-KEY-123", "fake_admin"))
  );

  // Real admin creates license
  const code = "MOTION-PRO-2026";
  await assertSucceeds(adminDb.collection("licenses").doc(code).set(validLicensePayload(code)));
  await assertSucceeds(adminDb.collection("licenses").get());

  // Non-admin cannot list all licenses or create one
  await assertFails(aliceDb.collection("licenses").get());
  await assertFails(
    aliceDb.collection("licenses").doc("ALICE-FREE-PRO").set(validLicensePayload("ALICE-FREE-PRO", ALICE_UID))
  );

  // Alice creates her profile and redeems the real license
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validFreeUserProfile(ALICE_UID))
  );
  await assertSucceeds(aliceDb.collection("licenses").doc(code).get());

  // Claim license on licenses/{code}
  await assertSucceeds(
    aliceDb.collection("licenses").doc(code).update({
      assignedUserId: ALICE_UID,
      assignedEmail: "alice@example.com",
      updatedAt: pastDate(1000),
    })
  );

  // Update Alice's profile to match the claimed license
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      licenseKey: code,
      tier: "PRO_CREATOR",
      maxDevices: 3,
      exportMonthlyLimit: 100,
      expiryDate: "2028-12-31",
      permissions: [
        "AI_VIDEO_CREATION",
        "VOICE_CLONING",
        "SRT_STUDIO",
        "AI_CODE_BRIDGE",
        "UHD_4K_EXPORT",
        "ADVANCED_EDITING",
      ],
      active: true,
      updatedAt: pastDate(500),
    })
  );

  // Bob cannot steal Alice's already-claimed license
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: "bob@example.com", email_verified: true })
    .firestore();
  await assertFails(
    bobDb.collection("licenses").doc(code).update({
      assignedUserId: BOB_UID,
      assignedEmail: "bob@example.com",
      updatedAt: pastDate(500),
    })
  );
});

// 5. Audit Logs Query Alignment & Immutability
test("Audit logs allow scoped owner queries, admin full queries, and reject updates/deletes", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true })
    .firestore();
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();

  const logRef = aliceDb.collection("auditLogs").doc("log_001");
  await assertSucceeds(
    logRef.set({
      actorUid: ALICE_UID,
      actorEmail: "alice@example.com",
      eventType: "PROJECT_EXPORT",
      description: "Rendered 1080P MP4",
      severity: "NORMAL",
      createdAt: pastDate(1000),
    })
  );

  // Scoped query matches rule
  await assertSucceeds(
    aliceDb.collection("auditLogs").where("actorUid", "==", ALICE_UID).get()
  );
  // Unfiltered query by non-admin fails
  await assertFails(aliceDb.collection("auditLogs").get());
  // Admin can list all audit logs
  await assertSucceeds(adminDb.collection("auditLogs").get());
  // Updates & deletes are forbidden for everyone (immutable)
  await assertFails(logRef.update({ description: "Erased" }));
  await assertFails(adminDb.collection("auditLogs").doc("log_001").delete());
});

// 6. Developer Mode Non-Secret Configs & Strict Secret Rejection
test("DevItems allows owner CRUD, blocks cross-user access, and rejects secret fields", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: "bob@example.com", email_verified: true })
    .firestore();

  const itemRef = aliceDb.collection("users").doc(ALICE_UID).collection("devItems").doc("prov_anthropic");
  await assertSucceeds(
    itemRef.set({
      userId: ALICE_UID,
      itemType: "AI_PROVIDER",
      title: "Anthropic Claude",
      payloadJson: JSON.stringify({ protocol: "ANTHROPIC", baseUrl: "https://api.anthropic.com", vaultKeyId: "vault_anthropic" }),
      createdAt: pastDate(2000),
      updatedAt: pastDate(2000),
    })
  );

  // Owner update succeeds when itemType & createdAt unchanged
  await assertSucceeds(
    itemRef.update({
      title: "Anthropic Claude Studio",
      updatedAt: pastDate(1000),
    })
  );

  // Reject any document containing an apiKey field
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devItems")
      .doc("bad_secret_doc")
      .set({
        userId: ALICE_UID,
        itemType: "AI_PROVIDER",
        title: "Leaked",
        payloadJson: "{}",
        apiKey: "sk-ant-should-never-be-stored",
        createdAt: pastDate(1000),
        updatedAt: pastDate(1000),
      })
  );

  // Cross-user read & write denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("devItems").doc("prov_anthropic").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("devItems").doc("prov_anthropic").delete()
  );
});

