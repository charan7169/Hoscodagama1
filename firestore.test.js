const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_citizen_01";
const BOB_UID = "bob_citizen_02";
const DOCTOR_UID = "doc_chen_01";
const DOCTOR_EMAIL = "dr.chen@metrohospital.org";
const DRIVER_UID = "drv_vega_01";
const DRIVER_EMAIL = "driver.vega@metrohospital.org";
const OTHER_STAFF_UID = "doc_other_02";
const OTHER_STAFF_EMAIL = "dr.other@stjude.org";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

test("Unauthenticated user: cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("hospitals").get());
  await assertFails(unauthDb.collection("staff_directory").doc(DOCTOR_EMAIL).get());
  await assertFails(unauthDb.collection("dispatches").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      role: "CITIZEN",
      bloodType: "O+",
      organDonor: false,
      createdAt: past,
      updatedAt: past,
    })
  );
});

test("UserProfile: Citizen-only registration, vitals update, role escalation denial, and isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      userId: ALICE_UID,
      email: "alice@example.com",
      displayName: "Alice Mercer",
      role: "CITIZEN",
      bloodType: "O+",
      allergies: "Penicillin",
      medications: "None",
      conditions: "Asthma",
      emergencyContactName: "Mark Mercer",
      emergencyContactPhone: "+1-555-0192",
      organDonor: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Update vitals + medical ID
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      latestHeartRateBpm: 94,
      latestSpo2Percent: 98,
      latestBp: "122/78",
      latestRhythmStatus: "Sinus Rhythm",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject self-assigned DOCTOR or DRIVER role on create or update
  await assertFails(
    bobDb.collection("users").doc(BOB_UID).set({
      uid: BOB_UID,
      userId: BOB_UID,
      displayName: "Bob",
      role: "DOCTOR",
      bloodType: "B+",
      organDonor: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      role: "DRIVER",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
});

test("StaffDirectory & Hospitals: in-app staff self-registration blocked; verified staff reads own record & toggles dutyStatus", async () => {
  const past = new Date(Date.now() - 5000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("hospitals").doc("hosp_metro").set({
      hospitalId: "hosp_metro",
      name: "Metro General Trauma Center",
      address: "100 Medical Plaza",
      latitude: 37.779,
      longitude: -122.415,
      erWaitMinutes: 6,
      icuBedsAvailable: 8,
      specialties: ["CARDIAC", "TRAUMA"],
      staffEmails: [DOCTOR_EMAIL, DRIVER_EMAIL],
      doctorCount: 1,
      driverCount: 1,
      updatedAt: past,
    });
    await db.collection("staff_directory").doc(DRIVER_EMAIL).set({
      email: DRIVER_EMAIL,
      displayName: "Carlos Vega",
      role: "DRIVER",
      hospitalId: "hosp_metro",
      hospitalName: "Metro General Trauma Center",
      department: "ALS Ambulance Fleet",
      unitCallsign: "MED-UNIT-402",
      dutyStatus: "ON_DUTY",
      createdAt: past,
      updatedAt: past,
    });
  });

  const driverDb = testEnv
    .authenticatedContext(DRIVER_UID, { email: DRIVER_EMAIL, email_verified: true })
    .firestore();
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true })
    .firestore();

  // Signed-in citizen can list/get hospitals for SOS & RAG
  await assertSucceeds(aliceDb.collection("hospitals").get());

  // Citizen CANNOT self-register as staff in staff_directory
  await assertFails(
    aliceDb.collection("staff_directory").doc("alice@example.com").set({
      email: "alice@example.com",
      displayName: "Alice",
      role: "DOCTOR",
      hospitalId: "hosp_metro",
      hospitalName: "Metro General Trauma Center",
      dutyStatus: "ON_DUTY",
      createdAt: past,
      updatedAt: past,
    })
  );

  // Staff CANNOT list entire staff_directory
  await assertFails(driverDb.collection("staff_directory").get());

  // Driver CAN read own staff record and toggle dutyStatus
  await assertSucceeds(driverDb.collection("staff_directory").doc(DRIVER_EMAIL).get());
  await assertSucceeds(
    driverDb.collection("staff_directory").doc(DRIVER_EMAIL).update({
      dutyStatus: "PAUSED",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Driver CANNOT escalate role or switch hospitalId
  await assertFails(
    driverDb.collection("staff_directory").doc(DRIVER_EMAIL).update({
      role: "DOCTOR",
      updatedAt: new Date(Date.now() - 200),
    })
  );
});

test("Dispatches: Citizen SOS -> Driver Onboarding & ETA -> Doctor Vitals, Trauma Bay & Treatment Notes", async () => {
  const created = new Date(Date.now() - 10000);
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true })
    .firestore();
  const driverDb = testEnv
    .authenticatedContext(DRIVER_UID, { email: DRIVER_EMAIL, email_verified: true })
    .firestore();
  const doctorDb = testEnv
    .authenticatedContext(DOCTOR_UID, { email: DOCTOR_EMAIL, email_verified: true })
    .firestore();
  const otherDoctorDb = testEnv
    .authenticatedContext(OTHER_STAFF_UID, { email: OTHER_STAFF_EMAIL, email_verified: true })
    .firestore();

  // Citizen creates SOS targeting Metro General Trauma Center
  await assertSucceeds(
    aliceDb.collection("dispatches").doc("disp_001").set({
      citizenUid: ALICE_UID,
      citizenName: "Alice Mercer",
      citizenEmail: "alice@example.com",
      bloodType: "O+",
      allergies: "Penicillin",
      hospitalId: "hosp_metro",
      hospitalName: "Metro General Trauma Center",
      hospitalStaffEmails: [DOCTOR_EMAIL, DRIVER_EMAIL],
      assignedUnit: "MED-UNIT-402",
      category: "CARDIAC",
      triageLevel: "IMMEDIATE",
      status: "DISPATCHED",
      etaMinutes: 7,
      heartRateBpm: 118,
      spo2Percent: 95,
      bpText: "145/92",
      rhythmStatus: "Sinus Tachycardia",
      latitude: 37.7749,
      longitude: -122.4194,
      pickupAddress: "742 Evergreen Ave, San Francisco",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Driver and Doctor at Metro Hospital can query dispatches for their hospital
  await assertSucceeds(
    driverDb
      .collection("dispatches")
      .where("hospitalStaffEmails", "array-contains", DRIVER_EMAIL)
      .get()
  );
  await assertSucceeds(
    doctorDb
      .collection("dispatches")
      .where("hospitalStaffEmails", "array-contains", DOCTOR_EMAIL)
      .get()
  );

  // Unrelated hospital doctor CANNOT read Metro dispatch
  await assertFails(otherDoctorDb.collection("dispatches").doc("disp_001").get());

  // Driver onboards patient and updates ETA + telemetry
  await assertSucceeds(
    driverDb.collection("dispatches").doc("disp_001").update({
      status: "PATIENT_ONBOARDED",
      etaMinutes: 5,
      assignedDriverEmail: DRIVER_EMAIL,
      driverLat: 37.776,
      driverLng: -122.417,
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Doctor updates patient heart rate, trauma bay, admitting diagnosis & treatment verification
  await assertSucceeds(
    doctorDb.collection("dispatches").doc("disp_001").update({
      heartRateBpm: 92,
      spo2Percent: 99,
      traumaBay: "Trauma Bay 2",
      admittingDiagnosis: "Acute Anterior STEMI",
      treatmentNotes: "Aspirin 325mg administered; cath lab team alerted.",
      treatmentNotesVerified: true,
      verifiedByDoctorName: "Dr. Sarah Chen",
      status: "ARRIVED_AT_ER",
      etaMinutes: 0,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    doctorDb.collection("dispatches").doc("disp_001").update({
      status: "RESOLVED",
      etaMinutes: 0,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Terminal state lock prevents post-resolution edits
  await assertFails(
    driverDb.collection("dispatches").doc("disp_001").update({
      etaMinutes: 12,
      updatedAt: new Date(Date.now() - 100),
    })
  );
});

test("Email/Password Admin-Provisioned Staff via users/{uid}: role lookup, hospital dispatch access & cross-hospital isolation", async () => {
  const past = new Date(Date.now() - 8000);
  const sarahUid = "sarah_doc_uid";
  const carlosUid = "carlos_drv_uid";
  const outsideUid = "outside_doc_uid";

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(sarahUid).set({
      uid: sarahUid,
      userId: sarahUid,
      email: "sarah.chen@hoscodagama.med",
      displayName: "Dr. Sarah Chen",
      role: "DOCTOR",
      hospitalId: "hosp_metro",
      hospitalName: "Metro General Trauma Center",
      dutyStatus: "ON_DUTY",
      createdAt: past,
      updatedAt: past,
    });
    await db.collection("users").doc(carlosUid).set({
      uid: carlosUid,
      userId: carlosUid,
      email: "carlos.rivera@hoscodagama.med",
      displayName: "Carlos Rivera",
      role: "DRIVER",
      hospitalId: "hosp_metro",
      hospitalName: "Metro General Trauma Center",
      unitCallsign: "AMB-101",
      dutyStatus: "ON_DUTY",
      createdAt: past,
      updatedAt: past,
    });
    await db.collection("users").doc(outsideUid).set({
      uid: outsideUid,
      userId: outsideUid,
      email: "other@stjude.med",
      displayName: "Dr. Outside",
      role: "DOCTOR",
      hospitalId: "hosp_stjude",
      hospitalName: "St. Jude Memorial",
      dutyStatus: "ON_DUTY",
      createdAt: past,
      updatedAt: past,
    });
    await db.collection("dispatches").doc("disp_hosp_01").set({
      citizenUid: ALICE_UID,
      citizenName: "Alice Mercer",
      hospitalId: "hosp_metro",
      hospitalName: "Metro General Trauma Center",
      hospitalStaffEmails: [],
      assignedUnit: "AMB-101",
      category: "TRAUMA",
      triageLevel: "IMMEDIATE",
      status: "DISPATCHED",
      etaMinutes: 6,
      latitude: 37.7749,
      longitude: -122.4194,
      pickupAddress: "120 Market St, San Francisco",
      createdAt: past,
      updatedAt: past,
    });
  });

  // Email/Password contexts where email_verified is false
  const sarahDb = testEnv
    .authenticatedContext(sarahUid, { email: "sarah.chen@hoscodagama.med", email_verified: false })
    .firestore();
  const carlosDb = testEnv
    .authenticatedContext(carlosUid, { email: "carlos.rivera@hoscodagama.med", email_verified: false })
    .firestore();
  const outsideDb = testEnv
    .authenticatedContext(outsideUid, { email: "other@stjude.med", email_verified: false })
    .firestore();

  await assertSucceeds(sarahDb.collection("users").doc(sarahUid).get());
  await assertSucceeds(
    sarahDb.collection("dispatches").where("hospitalId", "==", "hosp_metro").get()
  );
  await assertSucceeds(
    carlosDb.collection("users").doc(carlosUid).update({
      dutyStatus: "PAUSED",
      latitude: 37.775,
      longitude: -122.418,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    carlosDb.collection("dispatches").doc("disp_hosp_01").update({
      status: "EN_ROUTE_TO_PATIENT",
      etaMinutes: 4,
      driverLat: 37.775,
      driverLng: -122.418,
      updatedAt: new Date(Date.now() - 900),
    })
  );
  await assertSucceeds(
    sarahDb.collection("dispatches").doc("disp_hosp_01").update({
      traumaBay: "Bay 1",
      treatmentNotesVerified: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-hospital staff CANNOT read or update hosp_metro dispatches
  await assertFails(outsideDb.collection("dispatches").doc("disp_hosp_01").get());
});

test("StaffDirectory fallback: email/password staff without users/{uid} doc can read own record and access hospital dispatches", async () => {
  const past = new Date(Date.now() - 6000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("staff_directory").doc("er.doc@hoscodagama.med").set({
      email: "er.doc@hoscodagama.med",
      displayName: "Dr. Elena Vance",
      role: "DOCTOR",
      hospitalId: "hosp_metro",
      hospitalName: "Metro General Trauma Center",
      dutyStatus: "ON_DUTY",
      createdAt: past,
      updatedAt: past,
    });
    await db.collection("dispatches").doc("disp_hosp_02").set({
      citizenUid: ALICE_UID,
      citizenName: "Alice Mercer",
      hospitalId: "hosp_metro",
      hospitalName: "Metro General Trauma Center",
      hospitalStaffEmails: ["er.doc@hoscodagama.med"],
      assignedUnit: "MED-UNIT-402",
      category: "CARDIAC",
      triageLevel: "IMMEDIATE",
      status: "DISPATCHED",
      etaMinutes: 5,
      latitude: 37.7749,
      longitude: -122.4194,
      createdAt: past,
      updatedAt: past,
    });
  });

  const erDocDb = testEnv
    .authenticatedContext("er_doc_uid", { email: "er.doc@hoscodagama.med", email_verified: false })
    .firestore();

  await assertSucceeds(erDocDb.collection("staff_directory").doc("er.doc@hoscodagama.med").get());
  await assertSucceeds(
    erDocDb.collection("dispatches").where("hospitalStaffEmails", "array-contains", "er.doc@hoscodagama.med").get()
  );
  await assertSucceeds(
    erDocDb.collection("dispatches").doc("disp_hosp_02").update({
      traumaBay: "Resus A",
      updatedAt: new Date(Date.now() - 400),
    })
  );
});

test("Cross-role sharing: Citizen syncs Medical ID to dispatch; staff queries hospitalId + unassigned and claims unassigned dispatch", async () => {
  const past = new Date(Date.now() - 7000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("staff_directory").doc("fleet.driver@hoscodagama.med").set({
      email: "fleet.driver@hoscodagama.med",
      displayName: "Fleet Driver",
      role: "DRIVER",
      hospitalId: "hosp_metro",
      hospitalName: "Metro General Trauma Center",
      unitCallsign: "AMB-77",
      dutyStatus: "ON_DUTY",
      createdAt: past,
      updatedAt: past,
    });
  });

  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true })
    .firestore();
  const fleetDb = testEnv
    .authenticatedContext("fleet_uid", { email: "fleet.driver@hoscodagama.med", email_verified: false })
    .firestore();

  // Citizen creates unassigned dispatch (empty hospitalStaffEmails)
  await assertSucceeds(
    aliceDb.collection("dispatches").doc("disp_unassigned").set({
      citizenUid: ALICE_UID,
      citizenName: "Alice Mercer",
      hospitalId: "unassigned",
      hospitalName: "Nearest Grid ER",
      hospitalStaffEmails: [],
      assignedUnit: "CARDIAC-1",
      category: "CARDIAC",
      triageLevel: "IMMEDIATE",
      status: "DISPATCHED",
      etaMinutes: 5,
      latitude: 37.7749,
      longitude: -122.4194,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Citizen syncs Medical ID & SBAR brief directly onto active dispatch
  await assertSucceeds(
    aliceDb.collection("dispatches").doc("disp_unassigned").update({
      bloodType: "O-",
      allergies: "Penicillin",
      emergencyContactName: "Mark Mercer",
      emergencyContactPhone: "555-0192",
      organDonor: true,
      handoffBrief: "SBAR: Acute chest tightness with Penicillin allergy.",
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Staff in staff_directory queries by hospitalId in ["hosp_metro", "unassigned"] and by hospitalName
  await assertSucceeds(
    fleetDb
      .collection("dispatches")
      .where("hospitalId", "in", ["hosp_metro", "unassigned"])
      .get()
  );
  await assertSucceeds(
    fleetDb
      .collection("dispatches")
      .where("hospitalName", "==", "Metro General Trauma Center")
      .get()
  );

  // Driver claims the unassigned dispatch for Metro Hospital and shares live GPS
  await assertSucceeds(
    fleetDb.collection("dispatches").doc("disp_unassigned").update({
      hospitalId: "hosp_metro",
      hospitalName: "Metro General Trauma Center",
      status: "EN_ROUTE_TO_PATIENT",
      etaMinutes: 4,
      assignedDriverEmail: "fleet.driver@hoscodagama.med",
      assignedDriverName: "Fleet Driver",
      driverLat: 37.7755,
      driverLng: -122.4188,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Driver marks At Scene (PATIENT_ONBOARDED) -> Transporting (EN_ROUTE_TO_HOSPITAL)
  await assertSucceeds(
    fleetDb.collection("dispatches").doc("disp_unassigned").update({
      status: "PATIENT_ONBOARDED",
      etaMinutes: 5,
      driverLat: 37.7751,
      driverLng: -122.4192,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertSucceeds(
    fleetDb.collection("dispatches").doc("disp_unassigned").update({
      status: "EN_ROUTE_TO_HOSPITAL",
      etaMinutes: 4,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Citizen can list own Dispatch Log via where("citizenUid", "==", ALICE_UID)
  await assertSucceeds(
    aliceDb.collection("dispatches").where("citizenUid", "==", ALICE_UID).get()
  );
});

test("Legacy minimal Citizen users/{uid} doc can update Medical ID and maintain unlimited Health Portfolio", async () => {
  const created = new Date(Date.now() - 10000);
  // Seed minimal login-created Citizen doc (missing userId, bloodType, organDonor, updatedAt)
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      email: "alice@example.com",
      displayName: "Alice Mercer",
      role: "CITIZEN",
      createdAt: created,
    });
    await db.collection("users").doc(DOCTOR_UID).set({
      uid: DOCTOR_UID,
      email: DOCTOR_EMAIL,
      displayName: "Dr. Sarah Chen",
      role: "DOCTOR",
      hospitalId: "hosp_metro",
      hospitalName: "Metro General Trauma Center",
      createdAt: created,
    });
  });

  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: "bob@example.com", email_verified: true })
    .firestore();
  const doctorDb = testEnv
    .authenticatedContext(DOCTOR_UID, { email: DOCTOR_EMAIL, email_verified: false })
    .firestore();

  // Citizen saves Medical ID (including userId backfill and updatedAt)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      uid: ALICE_UID,
      userId: ALICE_UID,
      displayName: "Alice Mercer",
      bloodType: "O-",
      allergies: "Penicillin",
      organDonor: true,
      insuranceSummary: "BlueCross #9981",
      healthDocumentsCount: 2,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Citizen attaches multiple Health Portfolio documents (shared & private)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("health_documents").doc("doc_ins_1").set({
      userId: ALICE_UID,
      title: "Insurance Card Front.jpg",
      category: "INSURANCE",
      mimeType: "image/jpeg",
      fileSizeBytes: 120400,
      localUri: "content://media/picker/1",
      thumbnailBase64: "abc123",
      extractedNote: "Policy #BC-9981",
      sharedWithHospitals: true,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("health_documents").doc("doc_priv_2").set({
      userId: ALICE_UID,
      title: "Private Personal Note.pdf",
      category: "HEALTH_RECORD",
      mimeType: "application/pdf",
      fileSizeBytes: 45000,
      sharedWithHospitals: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Hospital Doctor can list and read shared portfolio docs, NOT unshared docs
  await assertSucceeds(
    doctorDb.collection("users").doc(ALICE_UID).collection("health_documents")
      .where("sharedWithHospitals", "==", true)
      .get()
  );
  await assertSucceeds(
    doctorDb.collection("users").doc(ALICE_UID).collection("health_documents").doc("doc_ins_1").get()
  );
  await assertFails(
    doctorDb.collection("users").doc(ALICE_UID).collection("health_documents").doc("doc_priv_2").get()
  );

  // Another Citizen (Bob) CANNOT read or write Alice's Health Portfolio
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("health_documents").doc("doc_ins_1").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("health_documents").doc("doc_ins_1").delete()
  );
});

test("Driver live GPS telemetry fields (heading, speed, accuracy, driverLocationUpdatedAt) and Citizen Dispatch Log read succeed", async () => {
  const past = new Date(Date.now() - 8000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      email: "alice@example.com",
      displayName: "Alice Mercer",
      role: "CITIZEN",
      createdAt: "2026-11-22T08:00:00Z",
    });
    await db.collection("staff_directory").doc(DRIVER_EMAIL).set({
      email: DRIVER_EMAIL,
      displayName: "Carlos Rivera",
      role: "DRIVER",
      hospitalId: "hosp_metro",
      hospitalName: "Metro General Trauma Center",
      unitCallsign: "AMB-402",
      dutyStatus: "ON_DUTY",
      createdAt: past,
      updatedAt: past,
    });
    await db.collection("dispatches").doc("disp_live_gps").set({
      citizenUid: ALICE_UID,
      citizenName: "Alice Mercer",
      hospitalId: "hosp_metro",
      hospitalName: "Metro General Trauma Center",
      hospitalStaffEmails: [DRIVER_EMAIL],
      assignedUnit: "AMB-402",
      category: "CARDIAC",
      triageLevel: "IMMEDIATE",
      status: "DISPATCHED",
      etaMinutes: 6,
      latitude: 37.7749,
      longitude: -122.4194,
      hospitalLat: 37.7810,
      hospitalLng: -122.4110,
      driverLat: 37.7810,
      driverLng: -122.4110,
      createdAt: past,
      updatedAt: past,
    });
  });

  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true })
    .firestore();
  const driverDb = testEnv
    .authenticatedContext(DRIVER_UID, { email: DRIVER_EMAIL, email_verified: false })
    .firestore();

  // Citizen updates legacy Medical ID (with string createdAt preserved & empty bloodType handled)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      uid: ALICE_UID,
      userId: ALICE_UID,
      displayName: "Alice Mercer",
      bloodType: "O+",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Driver streams real GPS telemetry + dynamic ETA during EN_ROUTE_TO_PATIENT -> PATIENT_ONBOARDED -> EN_ROUTE_TO_HOSPITAL -> ARRIVED_AT_ER
  await assertSucceeds(
    driverDb.collection("dispatches").doc("disp_live_gps").update({
      status: "EN_ROUTE_TO_PATIENT",
      etaMinutes: 4,
      assignedDriverEmail: DRIVER_EMAIL,
      assignedDriverName: "Carlos Rivera",
      assignedUnit: "AMB-402",
      driverLat: 37.7785,
      driverLng: -122.4145,
      driverHeading: 218.5,
      driverSpeedMps: 11.4,
      driverAccuracyMeters: 7.5,
      driverLocationUpdatedAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(
    driverDb.collection("dispatches").doc("disp_live_gps").update({
      status: "PATIENT_ONBOARDED",
      etaMinutes: 5,
      driverLat: 37.7749,
      driverLng: -122.4194,
      driverHeading: 42.0,
      driverSpeedMps: 0.0,
      driverAccuracyMeters: 5.0,
      driverLocationUpdatedAt: new Date(Date.now() - 300),
      updatedAt: new Date(Date.now() - 300),
    })
  );

  await assertSucceeds(
    driverDb.collection("dispatches").doc("disp_live_gps").update({
      status: "EN_ROUTE_TO_HOSPITAL",
      etaMinutes: 3,
      driverLat: 37.7775,
      driverLng: -122.4150,
      driverHeading: 45.2,
      driverSpeedMps: 13.8,
      driverAccuracyMeters: 6.2,
      driverLocationUpdatedAt: new Date(Date.now() - 200),
      updatedAt: new Date(Date.now() - 200),
    })
  );

  await assertSucceeds(
    driverDb.collection("dispatches").doc("disp_live_gps").update({
      status: "ARRIVED_AT_ER",
      etaMinutes: 0,
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Citizen reads Dispatch Log without permission errors
  await assertSucceeds(
    aliceDb.collection("dispatches").where("citizenUid", "==", ALICE_UID).get()
  );
});
