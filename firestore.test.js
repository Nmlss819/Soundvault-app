import test, { before, after, beforeEach } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import { createRequire } from "node:module";

const require = createRequire("/usr/local/lib/node_modules/@firebase/rules-unit-testing/package.json");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");
const {
  doc,
  getDoc,
  setDoc,
  updateDoc,
  deleteDoc,
  serverTimestamp,
} = require("firebase/firestore");

const PROJECT_ID = "gen-lang-client-0440463961";
const DB_ID = "ai-studio-android-soundvau-db36ad88-1790-4ec0-8939-20a7cc48d108";

let testEnv;

function validProfile(uid) {
  return {
    uid,
    displayName: "Alex Studio",
    email: "alex@example.com",
    photoUrl: "",
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
}

function validFolder(uid, folderId = "folder_custom_1") {
  return {
    id: folderId,
    userId: uid,
    name: "Discord Clips",
    iconKey: "bolt",
    colorIndex: 2,
    isSystemDefault: false,
    sortOrder: 100,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
}

function validSound(uid, soundId = "mi_vine_boom", overrides = {}) {
  return {
    id: soundId,
    userId: uid,
    title: "Vine Boom",
    description: "Classic meme bass boom",
    category: "Memes",
    sourceType: "MYINSTANTS",
    sourceUrl: "https://www.myinstants.com/media/sounds/vine-boom.mp3",
    audioBase64: "",
    fileSizeBytes: 24500,
    durationMs: 950,
    format: "MP3",
    isFavorite: true,
    folderId: "folder_custom_1",
    colorIndex: 1,
    playCount: 3,
    isUploaded: false,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
    ...overrides,
  };
}

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      host: "127.0.0.1",
      port: 8085,
      rules: fs.readFileSync("firestore.rules", "utf8"),
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  await testEnv.clearFirestore();
});

test("unauthenticated guest user cannot read or write profiles, folders, or sounds", async () => {
  const guestDb = testEnv.unauthenticatedContext().firestore(DB_ID);
  await assertFails(getDoc(doc(guestDb, "users", "userA")));
  await assertFails(setDoc(doc(guestDb, "users", "userA"), validProfile("userA")));
  await assertFails(setDoc(doc(guestDb, "users", "userA", "folders", "folder_custom_1"), validFolder("userA")));
  await assertFails(setDoc(doc(guestDb, "users", "userA", "sounds", "mi_vine_boom"), validSound("userA")));
});

test("owner can create, read, update, and delete their profile, folders, and sounds", async () => {
  const userADb = testEnv.authenticatedContext("userA").firestore(DB_ID);

  await assertSucceeds(setDoc(doc(userADb, "users", "userA"), validProfile("userA")));
  await assertSucceeds(getDoc(doc(userADb, "users", "userA")));

  const folderRef = doc(userADb, "users", "userA", "folders", "folder_custom_1");
  await assertSucceeds(setDoc(folderRef, validFolder("userA")));
  await assertSucceeds(updateDoc(folderRef, { name: "Stream Alerts", updatedAt: serverTimestamp() }));

  const soundRef = doc(userADb, "users", "userA", "sounds", "mi_vine_boom");
  await assertSucceeds(setDoc(soundRef, validSound("userA")));
  await assertSucceeds(updateDoc(soundRef, { playCount: 4, folderId: "", updatedAt: serverTimestamp() }));
  await assertSucceeds(getDoc(soundRef));
  await assertSucceeds(deleteDoc(soundRef));
  await assertSucceeds(deleteDoc(folderRef));
});

test("user-uploaded sound enforces payload rules and succeeds when valid", async () => {
  const userADb = testEnv.authenticatedContext("userA").firestore(DB_ID);

  // Valid file upload with bounded base64 audio payload
  await assertSucceeds(
    setDoc(
      doc(userADb, "users", "userA", "sounds", "upload_1"),
      validSound("userA", "upload_1", {
        sourceType: "USER_UPLOAD",
        sourceUrl: "",
        audioBase64: "UklGRiQAAABXQVZFZm10IBAAAAABAAEA",
        isUploaded: true,
        category: "Uploaded",
      }),
    ),
  );

  // Reject USER_UPLOAD with empty audioBase64
  await assertFails(
    setDoc(
      doc(userADb, "users", "userA", "sounds", "upload_empty"),
      validSound("userA", "upload_empty", {
        sourceType: "USER_UPLOAD",
        sourceUrl: "",
        audioBase64: "",
        isUploaded: true,
      }),
    ),
  );

  // Reject USER_UPLOAD exceeding 650,000 base64 chars
  await assertFails(
    setDoc(
      doc(userADb, "users", "userA", "sounds", "upload_huge"),
      validSound("userA", "upload_huge", {
        sourceType: "USER_UPLOAD",
        sourceUrl: "",
        audioBase64: "A".repeat(650001),
        isUploaded: true,
      }),
    ),
  );
});

test("cross-user isolation blocks User B from reading or mutating User A data", async () => {
  const userADb = testEnv.authenticatedContext("userA").firestore(DB_ID);
  const userBDb = testEnv.authenticatedContext("userB").firestore(DB_ID);

  await assertSucceeds(setDoc(doc(userADb, "users", "userA", "sounds", "mi_vine_boom"), validSound("userA")));
  await assertFails(getDoc(doc(userBDb, "users", "userA", "sounds", "mi_vine_boom")));
  await assertFails(setDoc(doc(userBDb, "users", "userA", "sounds", "hack"), validSound("userA", "hack")));
  await assertFails(deleteDoc(doc(userBDb, "users", "userA", "sounds", "mi_vine_boom")));
});

test("rejects spoofed userId, unknown fields, and immutable field mutation", async () => {
  const userADb = testEnv.authenticatedContext("userA").firestore(DB_ID);

  await assertFails(
    setDoc(doc(userADb, "users", "userA", "sounds", "bad_owner"), validSound("userB", "bad_owner")),
  );
  await assertFails(
    setDoc(doc(userADb, "users", "userA", "sounds", "extra_field"), {
      ...validSound("userA", "extra_field"),
      hackerFlag: true,
    }),
  );

  const soundRef = doc(userADb, "users", "userA", "sounds", "mi_vine_boom");
  await assertSucceeds(setDoc(soundRef, validSound("userA")));
  await assertFails(updateDoc(soundRef, { userId: "userB", updatedAt: serverTimestamp() }));
});
