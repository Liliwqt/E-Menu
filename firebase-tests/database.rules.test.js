import fs from "node:fs";
import { createHash } from "node:crypto";
import { after, before, beforeEach, test } from "node:test";
import assert from "node:assert/strict";
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
} from "@firebase/rules-unit-testing";
import { get, ref, set, update, remove } from "firebase/database";

const projectId = "demo-menu-kiosk";
const rules = fs.readFileSync(
  new URL("./database.rules.json", import.meta.url),
  "utf8"
);
const enabledUid = process.env.KIOSK_UID_1 ?? "REPLACE_WITH_KIOSK_UID_1";
const companyId = "company-sugar-cafe";
const branchId = "branch-sugar-cafe-nivel-hills";
const otherBranchId = "branch-sugar-cafe-it-park";
const branchPath = `${companyId}/branches/${branchId}`;
const managerUid = "company-manager";
const companyKioskUid = "company-kiosk";
// Role-gating fixtures. `managerUid` above is the COMPANY owner (it sits in
// ownerUids). These two are the delegated roles underneath them.
const branchManagerUid = "branch-manager";
const staffUid = "branch-staff";
const outsiderUid = "outside-company-user";
let testEnv;

before(async () => {
  testEnv = await initializeTestEnvironment({ projectId, database: { rules } });
});

beforeEach(async () => {
  await testEnv.clearDatabase();
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.database();
    await set(ref(db), {
      accounts: Object.fromEntries([
        [managerUid, "owner"], [branchManagerUid, "manager"], [staffUid, "staff"],
      ].map(([uid, role]) => [uid, { uid, companyId, activeBranchId: branchId, role }])),
      billingEntitlements: {
        [companyId]: {
          [branchId]: {
            companyId, branchId, ownerUid: managerUid, plan: 'basic',
            subscriptionStatus: 'active', periodStartAt: Date.now(),
            periodEndAt: Date.now() + 86400000,
          },
          [otherBranchId]: {
            companyId, branchId: otherBranchId, ownerUid: managerUid, plan: 'basic',
            subscriptionStatus: 'active', periodStartAt: Date.now(),
            periodEndAt: Date.now() + 86400000,
          },
        },
      },
      branch2: {
        categories: { Drinks: { coffee: { name: "Coffee", price: 100 } } },
        appSettings: { backgroundTheme: "Dark" },
        inventory: {
          Drinks: { coffee: { sizes: { Medium: { stock: 5 } } } },
        },
      },
      [companyId]: {
        companyProfile: {
          companyId,
          companyName: "Sugar Cafe Group",
          ownerUids: { [managerUid]: true },
        },
        users: {
          [managerUid]: {
            uid: managerUid,
            email: "manager@example.com",
            companyId,
            companyRole: "owner",
            role: "owner",
            workspace: { companyId, branchId, onboardingComplete: true },
            branchIds: { [branchId]: true },
          },
          [branchManagerUid]: {
            uid: branchManagerUid,
            email: "bm@example.com",
            companyId,
            companyRole: "manager",
            role: "manager",
            workspace: { companyId, branchId, onboardingComplete: true },
            branchIds: { [branchId]: true },
          },
          [staffUid]: {
            uid: staffUid,
            email: "staff@example.com",
            companyId,
            companyRole: "staff",
            role: "staff",
            workspace: { companyId, branchId, onboardingComplete: true },
            branchIds: { [branchId]: true },
          },
        },
        branches: {
          [branchId]: {
            branchProfile: {
              branchId,
              branchName: "Nivel Hills",
              companyId,
              ownerUid: managerUid,
              // Structurally one manager per branch: the manager role is derived
              // from this pointer, not from the membership row alone.
              managerUid: branchManagerUid,
              plan: "free",
            },
            users: {
              [managerUid]: { uid: managerUid, role: "owner" },
              [branchManagerUid]: { uid: branchManagerUid, role: "manager" },
              [staffUid]: { uid: staffUid, role: "staff" },
            },
            kiosks: {},
            appSettings: { backgroundTheme: "Light" },
            categories: { Drinks: { coffee: { name: "Coffee", price: 100 } } },
            inventory: { Drinks: { coffee: { sizes: { Medium: { stock: 5 } } } } },
            analytics: { summary: { totalOrders: 1, totalRevenue: 100 } },
            deletedLogs: { "123E4567": { orderNumber: "123E4567", total: 100 } },
            inventoryHistory: { coffee: { "-N1": { type: "increase", quantity: 1 } } },
            menuLogs: { "-N1": { email: "manager@example.com", action: "Added item", timestamp: 1 } },
            logs: {},
          },
          [otherBranchId]: {
            branchProfile: {
              branchId: otherBranchId,
              branchName: "IT Park",
              companyId,
              ownerUid: managerUid,
              plan: "free",
            },
            users: {},
          },
        },
      },
    });
  });
});

after(async () => testEnv.cleanup());

function kiosk(uid) {
  return testEnv.authenticatedContext(uid, {
    firebase: { sign_in_provider: "anonymous" },
  }).database();
}

function validOrder(uid = enabledUid, id = "123e4567-e89b-12d3-a456-426614174000") {
  return {
    orderId: id,
    submittedByUid: uid,
    orderNumber: "123E4567",
    customerName: "Guest",
    items: [{ name: "Coffee", size: "Medium", quantity: 1, price: 100, subtotal: 100 }],
    total: 100,
    paymentMethod: "COUNTER",
    paymentStatus: "PAY_AT_COUNTER",
    timestamp: { ".sv": "timestamp" },
    inventoryProcessed: true,
    inventoryProcessedAt: { ".sv": "timestamp" },
    orderSource: "android_kiosk",
  };
}

test("company users can read only their company branches", async () => {
  const manager = testEnv.authenticatedContext(managerUid).database();
  const otherCompany = testEnv.authenticatedContext("other-company-user").database();

  await assertSucceeds(get(ref(manager, `${companyId}/branches/${branchId}/categories`)));
  await assertFails(get(ref(otherCompany, `${companyId}/branches/${branchId}/categories`)));
  await assertFails(get(ref(manager, "company-other/branches/other-branch/categories")));
});

// Mirror writeDeviceEnrollment: both authoritative records change in one update.
function enroll(db, uid, { branch = branchId, isActive = true, name } = {}) {
  const row = `${companyId}/branches/${branch}/kiosks/${uid}`;
  const pointer = `kioskEnrollments/${uid}`;
  const timestamp = { ".sv": "timestamp" };
  const changes = {
    [`${row}/isActive`]: isActive,
    [`${row}/lastActiveAt`]: timestamp,
    [`${pointer}/companyId`]: companyId,
    [`${pointer}/branchId`]: branch,
    [`${pointer}/isActive`]: isActive,
    [`${pointer}/updatedAt`]: timestamp,
  };
  if (name !== undefined) {
    changes[`${row}/kioskUid`] = uid;
    changes[`${row}/name`] = name;
    changes[`${row}/registeredAt`] = timestamp;
  }
  return update(ref(db), changes);
}

test("a branch owner can enroll a kiosk and only that kiosk can read its pointer", async () => {
  const owner = testEnv.authenticatedContext(managerUid).database();
  const device = kiosk(companyKioskUid);
  const other = kiosk("company-other-kiosk");
  const path = `kioskEnrollments/${companyKioskUid}`;
  const name = "Nivel Hills Kiosk";
  await assertFails(set(ref(owner, `${companyId}/${path}`), {
    kioskUid: companyKioskUid, companyId, branchId, isActive: true, name, registeredAt: 1,
  }));
  await assertSucceeds(enroll(owner, companyKioskUid, { name }));
  const pointer = (await get(ref(device, path))).val();
  assert.equal(pointer.companyId, companyId);
  assert.equal(pointer.branchId, branchId);
  assert.equal(pointer.isActive, true);
  await assertFails(get(ref(other, path)));
  await assertFails(get(ref(owner, path)));
  await assertFails(get(ref(other, `${companyId}/${path}`)));
});

test("branch deletion requires the trusted lifecycle service", async () => {
  const manager = testEnv.authenticatedContext(managerUid).database();
  const stranger = testEnv.authenticatedContext("stranger").database();

  // Even an owner must use the lifecycle service.
  await assertFails(remove(ref(manager, `${companyId}/branches/${otherBranchId}`)));
  // A stranger cannot remove a branch.
  await assertFails(remove(ref(stranger, `${companyId}/branches/${branchId}`)));
});

test("an enrolled device can read its branch but cannot write orders or stock", async () => {
  const manager = testEnv.authenticatedContext(managerUid).database();
  const kioskDb = kiosk(companyKioskUid);
  await assertSucceeds(enroll(manager, companyKioskUid, { name: "Nivel Hills Kiosk" }));
  assert.equal((await get(ref(kioskDb, `${branchPath}/inventory/Drinks/coffee/sizes/Medium/stock`))).val(), 5);

  const id = "123e4567-e89b-12d3-a456-426614174001";
  const order = validOrder(companyKioskUid, id);
  await assertFails(update(ref(kioskDb), {
    [`${companyId}/branches/${branchId}/logs/${id}`]: order,
    [`${companyId}/branches/${branchId}/inventory/Drinks/coffee/sizes/Medium/stock`]: 4,
  }));
  assert.equal((await get(ref(kioskDb, `${branchPath}/appSettings/backgroundTheme`))).val(), "Light");
  await assertFails(get(ref(kioskDb, `${companyId}/branches/${otherBranchId}/categories`)));
});

test("workspace onboarding creates a Starter trial, full workspace and owner account", async () => {
  const uid = "new-owner";
  const owner = testEnv.authenticatedContext(uid).database();
  const companyId = "company-touch-co-test";
  const branchId = "branch-touch-co-test";
  const branch = `${companyId}/branches/${branchId}`;
  const user = `${companyId}/users/${uid}`;
  const companyName = "Touch Co";
  const name = "Main";
  const email = "owner@example.com";
  const now = { ".sv": "timestamp" };
  const details = {
    location: "Cebu City", serviceType: "restaurant", contactPhone: "09321234567",
    currency: "PHP", timezone: "Asia/Manila", operatingHours: "9:00 AM - 9:00 PM",
  };
  const workspace = {
    companyId, companyName, businessName: companyName, branchId, branchName: name, ...details,
    onboardingComplete: false, createdAt: now,
    branches: { [branchId]: { companyId, branchId, name, ...details } },
  };

  // createWorkspace establishes ownership and the trial before operational writes.
  await assertSucceeds(set(ref(owner, `${companyId}/companyProfile`), {
    companyId, companyName, ownerUids: { [uid]: true }, createdAt: now,
  }));
  await assertSucceeds(set(ref(owner, `${branch}/branchProfile`), {
    companyId, branchId, branchName: name, ownerUid: uid,
  }));
  const entitlement = ref(owner, `billingEntitlements/${companyId}/${branchId}`);
  await assertSucceeds(set(entitlement, {
    companyId, branchId, ownerUid: uid, plan: "starter", subscriptionStatus: "trialing",
    periodStartAt: now, trialStartedAt: now, periodEndAt: Date.now() + 14 * 86400000,
  }));
  await assertFails(update(entitlement, { plan: "premium" }));
  const trial = (await assertSucceeds(get(entitlement))).val();
  assert.equal(trial.plan, "starter");
  assert.equal(trial.subscriptionStatus, "trialing");

  const extended = { businessName: companyName, companyName, name, ...details, createdAt: now };
  for (const [field, value] of Object.entries(extended)) {
    await assertSucceeds(set(ref(owner, `${branch}/branchProfile/${field}`), value));
  }
  await assertSucceeds(set(ref(owner, user), {
    uid, email, displayName: "Owner", photoURL: "", provider: "google", companyId, companyName,
    companyRole: "owner", role: "owner", branchIds: { [branchId]: true }, workspace,
    createdAt: now, updatedAt: now,
  }));
  await assertSucceeds(set(ref(owner, `${branch}/appSettings`), {
    businessName: companyName, branchLocation: details.location, currency: details.currency,
    timezone: details.timezone, operatingHours: details.operatingHours, backgroundTheme: "Default",
  }));
  await assertSucceeds(set(ref(owner, `${branch}/users/${uid}`), {
    uid, email, role: "owner", addedAt: now,
  }));
  await assertSucceeds(set(ref(owner, `${user}/workspace`), {
    ...workspace, onboardingComplete: true, updatedAt: now,
  }));
  const account = ref(owner, `accounts/${uid}`);
  const pointer = { uid, companyId, activeBranchId: branchId, updatedAt: now };
  await assertSucceeds(set(account, { ...pointer, role: "owner" }));
  await assertFails(set(account, pointer)); // Missing role.
  await assertFails(set(account, { activeBranchId: branchId, updatedAt: now }));

  // A completion-only stub used to redirect the owner to /home/null.
  const saved = (await assertSucceeds(get(account))).val();
  const home = (await assertSucceeds(get(ref(owner, `${saved.companyId}/users/${uid}/workspace`)))).val();
  assert.equal(saved.role, "owner");
  assert.equal(saved.activeBranchId, branchId);
  assert.equal(home.onboardingComplete, true);
  assert.equal(home.branchId, saved.activeBranchId);
  assert.deepEqual(home.branches, workspace.branches);
});

test("retry after partial company works", async () => {
  const owner = testEnv.authenticatedContext("new-owner").database();
  const co = "company-partial-test";
  const br = "branch-partial-test";
  // Emulate a first attempt that only wrote companyProfile (e.g. network failure mid-write).
  await assertSucceeds(set(ref(owner, `${co}/companyProfile`), {
    companyId: co,
    companyName: "Partial Co",
    ownerUids: { "new-owner": true },
  }));
  // Retry Step 1b: company profile already exists, now add the branch.
  await assertSucceeds(set(ref(owner, `${co}/branches/${br}/branchProfile`), {
    branchId: br,
    branchName: "Main",
    companyId: co,
    ownerUid: "new-owner",
    plan: "free",
  }));
});

// ===== Delegated roles: owner / branch manager / staff =====

test("legacy owner plan edits leave the shared entitlement and operations unchanged", async () => {
  const owner = testEnv.authenticatedContext(managerUid).database();
  const workspace = ref(owner, `${companyId}/users/${managerUid}/workspace`);
  const profile = ref(owner, `${branchPath}/branchProfile`);
  const order = validOrder();
  await testEnv.withSecurityRulesDisabled(async context => {
    await set(ref(context.database(), `${branchPath}/logs/${order.orderId}`), order);
  });

  // Even the owner must read operational resources separately from private branch data.
  await assertFails(get(ref(owner, branchPath)));
  const protectedPaths = [
    `${branchPath}/categories`, `${branchPath}/inventory`, `${branchPath}/logs`,
    `billingEntitlements/${companyId}/${branchId}`,
  ];
  const before = new Map();
  for (const path of protectedPaths) {
    const snapshot = await assertSucceeds(get(ref(owner, path)));
    assert.ok(snapshot.exists(), path);
    before.set(path, snapshot.val());
  }

  // Old clients wrote both display records sequentially; neither controls access.
  const trialEndsAt = Date.now() + 14 * 86400000;
  for (const billing of [
    { plan: "subscription", subscriptionStatus: "trialing", trialEndsAt },
    { plan: "free", subscriptionStatus: "inactive", trialEndsAt: null },
    { plan: "subscription", subscriptionStatus: "trialing", trialEndsAt: trialEndsAt + 1000 },
  ]) {
    const patch = { ...billing, updatedAt: { ".sv": "timestamp" } };
    await assertSucceeds(update(workspace, patch));
    await assertSucceeds(update(profile, patch));
    const home = (await assertSucceeds(get(workspace))).val();
    const branch = (await assertSucceeds(get(profile))).val();
    for (const record of [home, branch]) {
      assert.equal(record.plan, billing.plan);
      assert.equal(record.subscriptionStatus, billing.subscriptionStatus);
      assert.equal(record.trialEndsAt ?? null, billing.trialEndsAt);
      assert.equal(typeof record.updatedAt, "number");
    }
    assert.equal(home.onboardingComplete, true);
    assert.equal(home.branchId, branchId);
    assert.equal(branch.managerUid, branchManagerUid);
    for (const [path, value] of before) {
      assert.deepEqual((await assertSucceeds(get(ref(owner, path)))).val(), value, path);
    }
  }
});

for (const [role, uid] of [["manager", branchManagerUid], ["staff", staffUid]]) {
  test(`${role} can read the shared plan but cannot change it or owner billing metadata`, async () => {
    const owner = testEnv.authenticatedContext(managerUid).database();
    const member = testEnv.authenticatedContext(uid).database();
    const profilePath = `${branchPath}/branchProfile`;
    const workspacePath = `${companyId}/users/${managerUid}/workspace`;
    const entitlement = ref(member, `billingEntitlements/${companyId}/${branchId}`);
    const shared = (await assertSucceeds(get(entitlement))).val();
    assert.equal(shared.plan, "basic");
    assert.equal(shared.subscriptionStatus, "active");
    await assertFails(update(entitlement, { plan: "premium" }));
    await assertFails(remove(entitlement));
    const trial = {
      plan: "subscription", subscriptionStatus: "trialing", trialEndsAt: Date.now() + 14 * 86400000,
    };
    const free = { plan: "free", subscriptionStatus: "inactive", trialEndsAt: null };

    for (const [current, attempted] of [[free, trial], [trial, free]]) {
      await assertSucceeds(update(ref(owner, workspacePath), current));
      await assertSucceeds(update(ref(owner, profilePath), current));
      const profile = (await assertSucceeds(get(ref(member, profilePath)))).val();
      const workspace = (await assertSucceeds(get(ref(owner, workspacePath)))).val();
      for (const [field, value] of Object.entries(current)) {
        assert.equal(profile[field] ?? null, value);
        assert.equal(workspace[field] ?? null, value);
      }
      for (const path of [workspacePath, profilePath]) {
        await assertFails(update(ref(member, path), attempted));
        for (const [field, value] of Object.entries(attempted)) {
          await assertFails(set(ref(member, `${path}/${field}`), value));
        }
      }
      assert.deepEqual((await get(ref(member, profilePath))).val(), profile);
      assert.deepEqual((await get(ref(owner, workspacePath))).val(), workspace);
      assert.deepEqual((await get(entitlement)).val(), shared);
    }
  });
}

test("branch members can inspect restocks but cannot forge or erase inventory history", async () => {
  const history = `${branchPath}/inventoryHistory/coffee`;
  for (const uid of [staffUid, branchManagerUid, managerUid]) {
    const db = testEnv.authenticatedContext(uid).database();
    assert.equal((await get(ref(db, `${history}/-N1`))).val().quantity, 1);
    await assertFails(set(ref(db, `${history}/-N2`), { type: "increase", quantity: 2, userId: uid }));
    await assertFails(update(ref(db, `${history}/-N1`), { quantity: 99 }));
    await assertFails(remove(ref(db, `${history}/-N1`)));
  }
  await assertFails(get(ref(testEnv.authenticatedContext(outsiderUid).database(), history)));
});

test("managers and owners can inspect the menu audit trail but only the service writes it", async () => {
  const logs = `${branchPath}/menuLogs`;
  for (const uid of [staffUid, branchManagerUid, managerUid]) {
    const db = testEnv.authenticatedContext(uid).database();
    if (uid === staffUid) await assertFails(get(ref(db, logs)));
    else assert.equal((await get(ref(db, `${logs}/-N1`))).val().action, "Added item");
    await assertFails(set(ref(db, `${logs}/-M1`), {
      email: `${uid}@example.com`, action: "Added item", timestamp: 2,
    }));
    await assertFails(update(ref(db, `${logs}/-N1`), { action: "Edited item" }));
    await assertFails(remove(ref(db, `${logs}/-N1`)));
  }
});

test("staff can read the trash bin but not write it; only the owner can empty it", async () => {
  const staff = testEnv.authenticatedContext(staffUid).database();
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const owner = testEnv.authenticatedContext(managerUid).database();

  // Every member's BranchDataContext subscribes to deletedLogs, so reads stay open.
  await assertSucceeds(get(ref(staff, `${branchPath}/deletedLogs`)));

  // Discarding an order is a manager action; wiping the bin outright is not.
  await assertSucceeds(set(ref(manager, `${branchPath}/deletedLogs/ORDER-BM`), {
    orderNumber: "ORDER-BM",
    total: 50,
  }));
  await assertFails(set(ref(staff, `${branchPath}/deletedLogs/ORDER-ST`), {
    orderNumber: "ORDER-ST",
    total: 50,
  }));
  await assertSucceeds(remove(ref(owner, `${branchPath}/deletedLogs`)));
  await assertFails(remove(ref(manager, `${branchPath}/deletedLogs`)));
  await assertFails(remove(ref(staff, `${branchPath}/deletedLogs`)));
});

test("order processing can write analytics from any member's session", async () => {
  const staff = testEnv.authenticatedContext(staffUid).database();
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const outsider = testEnv.authenticatedContext(outsiderUid).database();

  // useAnalyticsProcessor() runs inside BranchDataContext, so whoever is signed
  // in processes new orders. Restricting this to managers would strand orders
  // placed on a staff-only shift, so every member may write.
  await assertSucceeds(set(ref(staff, `${branchPath}/analytics/processedOrders/o-1`), {
    orderId: "o-1",
    total: 10,
  }));
  await assertSucceeds(set(ref(manager, `${branchPath}/analytics/processedOrders/o-2`), {
    orderId: "o-2",
    total: 20,
  }));

  await assertFails(set(ref(outsider, `${branchPath}/analytics/processedOrders/o-3`), {
    orderId: "o-3",
    total: 30,
  }));
  await assertFails(get(ref(outsider, `${branchPath}/analytics`)));
});

test("the order ledger is closed to branch managers and staff", async () => {
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const staff = testEnv.authenticatedContext(staffUid).database();
  const id = "123e4567-e89b-12d3-a456-426614174010";
  const logsPath = `${branchPath}/logs`;

  await testEnv.withSecurityRulesDisabled(async (context) => {
    await set(ref(context.database(), `${logsPath}/${id}`), validOrder(companyKioskUid, id));
  });

  // Running the branch does not include rewriting its takings. OrdersPage hides
  // the trash action for kiosk orders and HistoryPage sends them to a read-only
  // view; these assertions keep the rules behind those screens.
  await assertFails(update(ref(manager, `${logsPath}/${id}`), { total: 1 }));
  await assertFails(update(ref(staff, `${logsPath}/${id}`), { total: 1 }));
  await assertFails(remove(ref(manager, `${logsPath}/${id}`)));
  await assertFails(remove(ref(staff, `${logsPath}/${id}`)));

  // Reading it back is what the dashboards do, so that stays open.
  await assertSucceeds(get(ref(manager, `${logsPath}/${id}`)));
  await assertSucceeds(get(ref(staff, `${logsPath}/${id}`)));
});

test("an order's recorded fields cannot be rewritten in place, even by the owner", async () => {
  const owner = testEnv.authenticatedContext(managerUid).database();
  const id = "123e4567-e89b-12d3-a456-426614174011";
  const logsPath = `${branchPath}/logs`;

  await testEnv.withSecurityRulesDisabled(async (context) => {
    await set(ref(context.database(), `${logsPath}/${id}`), validOrder(companyKioskUid, id));
  });

  // The broad branch grant has been removed: even an owner cannot erase an
  // order from the immutable ledger.
  await assertFails(remove(ref(owner, `${logsPath}/${id}`)));

  // Rewriting is a different matter and stays shut: submittedByUid is pinned to
  // the kiosk that placed the order, and any key the shape does not declare is
  // rejected, so tampering with an order means deleting it, not editing it.
  await assertFails(update(ref(owner, `${logsPath}/${id}`), { total: 1 }));
  await assertFails(update(ref(owner, `${logsPath}/${id}`), { analyticsExcluded: true }));
  await assertFails(update(ref(owner, `${logsPath}/${id}`), { customerName: "Someone Else" }));
});

// Mirror the portal's atomic team writes without depending on the web checkout.
function assignMember(db, actorUid, uid, role, { branch = branchId, replaced } = {}) {
  const path = `${companyId}/branches/${branch}`;
  const email = `${uid}@example.test`;
  const timestamp = { ".sv": "timestamp" };
  const changes = {
    [`${path}/users/${uid}`]: { uid, email, role, addedBy: actorUid, addedAt: timestamp },
    [`${companyId}/users/${uid}`]: {
      uid, email, displayName: "Team member", companyId, companyRole: role, role,
      branchIds: { [branch]: true }, workspace: { companyId, branchId: branch, onboardingComplete: true },
      createdAt: timestamp, updatedAt: timestamp,
    },
    [`accounts/${uid}`]: { uid, companyId, activeBranchId: branch, role, updatedAt: timestamp },
  };
  if (role === "manager") {
    changes[`${path}/branchProfile/managerUid`] = uid;
    if (replaced && replaced !== uid) {
      for (const row of [`${path}/users/${replaced}`, `${companyId}/users/${replaced}`, `accounts/${replaced}`]) {
        changes[`${row}/role`] = "staff";
        changes[`${row}/updatedAt`] = timestamp;
      }
      changes[`${companyId}/users/${replaced}/companyRole`] = "staff";
    }
  }
  return update(ref(db), changes);
}

function removeMember(db, uid) {
  return update(ref(db), {
    [`${branchPath}/users/${uid}`]: null,
    [`${companyId}/users/${uid}`]: null,
    [`accounts/${uid}`]: null,
  });
}

test("a branch manager cannot write outside the branch they run", async () => {
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const other = `${companyId}/branches/${otherBranchId}`;
  const tea = { name: "Tea", price: 90 };
  // Catalog structure is server-owned even in the manager's own branch.
  await assertFails(set(ref(manager, `${other}/categories/Drinks/tea`), tea));
  await assertFails(set(ref(manager, `${branchPath}/categories/Drinks/tea`), tea));
  await assertFails(set(ref(manager, `${other}/appSettings/backgroundTheme`), "Dark"));
  await assertFails(set(ref(manager, `${other}/users/new-hire`), { uid: "new-hire", role: "staff" }));
  await assertFails(assignMember(manager, branchManagerUid, "new-hire", "staff", { branch: otherBranchId }));
  await assertFails(get(ref(manager, "company-someone-else/branches/branch-x/categories")));
  await assertFails(remove(ref(manager, other)));
  await assertSucceeds(set(ref(manager, `${branchPath}/appSettings/backgroundTheme`), "Dark"));
  await assertSucceeds(assignMember(manager, branchManagerUid, "new-hire", "staff"));
});

test("a branch manager cannot promote anyone to manager", async () => {
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const owner = testEnv.authenticatedContext(managerUid).database();
  const handover = { replaced: branchManagerUid };
  await assertSucceeds(assignMember(manager, branchManagerUid, "new-hire", "staff"));
  for (const role of ["manager", "owner"]) {
    await assertFails(set(ref(manager, `${branchPath}/users/peer`), { uid: "peer", role }));
    await assertFails(set(ref(manager, `${branchPath}/users/new-hire/role`), role));
  }
  await assertFails(assignMember(manager, branchManagerUid, "new-hire", "manager", handover));
  await assertSucceeds(assignMember(owner, managerUid, "new-hire", "manager", handover));
});

test("replacing a manager means stepping the role down, not just moving the pointer", async () => {
  const owner = testEnv.authenticatedContext(managerUid).database();
  const outgoing = testEnv.authenticatedContext(branchManagerUid).database();
  const successor = testEnv.authenticatedContext("successor").database();
  const pointer = `${branchPath}/branchProfile/managerUid`;
  const theme = `${branchPath}/appSettings/backgroundTheme`;
  const handover = { replaced: branchManagerUid };

  await assertSucceeds(set(ref(outgoing, theme), "Dark"));
  await assertFails(set(ref(owner, pointer), "successor"));
  assert.equal((await get(ref(owner, pointer))).val(), branchManagerUid);
  await assertSucceeds(assignMember(outgoing, branchManagerUid, "first-hire", "staff"));
  await assertSucceeds(assignMember(owner, managerUid, "successor", "manager", handover));
  assert.equal((await get(ref(owner, pointer))).val(), "successor");
  for (const row of [`${branchPath}/users`, `${companyId}/users`, "accounts"]) {
    assert.equal((await get(ref(outgoing, `${row}/${branchManagerUid}/role`))).val(), "staff");
  }
  assert.equal((await get(ref(outgoing, `${companyId}/users/${branchManagerUid}/companyRole`))).val(), "staff");
  await assertFails(assignMember(owner, managerUid, "stale-successor", "manager", handover));
  await assertFails(set(ref(outgoing, theme), "Light"));
  await assertFails(set(ref(outgoing, `${branchPath}/users/extra`), { uid: "extra", role: "staff" }));
  await assertFails(assignMember(outgoing, branchManagerUid, "extra", "staff"));
  await assertSucceeds(set(ref(successor, theme), "Light"));
  await assertSucceeds(assignMember(successor, "successor", "extra", "staff"));
});

test("a branch with no manager hands every management action back to its owner", async () => {
  const owner = testEnv.authenticatedContext(managerUid).database();
  const neighbour = testEnv.authenticatedContext(branchManagerUid).database();
  const unmanaged = `${companyId}/branches/${otherBranchId}`;
  const settings = { businessName: "IT Park" };
  const target = { branch: otherBranchId };
  const device = { ...target, name: "Counter" };
  await assertFails(set(ref(neighbour, `${unmanaged}/categories/Drinks/tea`), { name: "Tea", price: 90 }));
  await assertFails(set(ref(neighbour, `${unmanaged}/appSettings`), settings));
  await assertFails(assignMember(neighbour, branchManagerUid, "new-hire", "staff", target));
  await assertFails(enroll(neighbour, "kiosk-1", device));
  await assertSucceeds(set(ref(owner, `${unmanaged}/appSettings`), settings));
  await assertSucceeds(assignMember(owner, managerUid, "new-hire", "staff", target));
  await assertSucceeds(enroll(owner, "kiosk-1", device));
  await assertSucceeds(assignMember(owner, managerUid, "successor", "manager", target));
  assert.equal((await get(ref(owner, `${unmanaged}/branchProfile/managerUid`))).val(), "successor");
});

test("removing a member clears the account record only in the owner's company", async () => {
  const owner = testEnv.authenticatedContext(managerUid).database();
  const staff = testEnv.authenticatedContext(staffUid).database();
  await assertFails(get(ref(owner, `accounts/${staffUid}`)));
  await assertSucceeds(removeMember(owner, staffUid));
  assert.equal((await get(ref(staff, `accounts/${staffUid}`))).exists(), false);
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await set(ref(context.database(), "accounts/someone-else"), {
      uid: "someone-else", companyId: "company-someone-else", activeBranchId: "branch-someone-else", role: "staff",
    });
  });
  await assertFails(remove(ref(owner, "accounts/someone-else")));
});

test("a signed-in stranger cannot write itself into a company or branch", async () => {
  const stranger = testEnv.authenticatedContext(outsiderUid).database();
  await assertFails(set(ref(stranger, `${companyId}/users/${outsiderUid}`), {
    uid: outsiderUid, email: "x@example.com", companyId, companyRole: "manager", role: "manager",
    branchIds: { [branchId]: true }, workspace: { companyId, branchId, onboardingComplete: true },
  }));
  for (const role of ["manager", "staff"]) {
    await assertFails(set(ref(stranger, `${branchPath}/users/${outsiderUid}`), { uid: outsiderUid, role }));
  }
  await assertFails(set(ref(stranger, `accounts/${outsiderUid}`), {
    uid: outsiderUid, companyId, activeBranchId: branchId, role: "manager",
  }));
  await assertFails(set(ref(stranger, `${branchPath}/branchProfile/managerUid`), outsiderUid));
  await assertFails(get(ref(stranger, `${branchPath}/categories`)));
  await assertSucceeds(set(ref(stranger, "company-stranger-own/companyProfile"), {
    companyId: "company-stranger-own", companyName: "Stranger Co", ownerUids: { [outsiderUid]: true },
  }));
});

test("members maintain their own records without being able to re-rank themselves", async () => {
  const staff = testEnv.authenticatedContext(staffUid).database();
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const profile = `${companyId}/users/${staffUid}`;
  const membership = `${branchPath}/users/${staffUid}`;
  await assertSucceeds(update(ref(staff, profile), { displayName: "Renamed" }));
  assert.equal((await get(ref(staff, membership))).val().role, "staff");
  // Self-service covers profile fields, not even a same-role rewrite of the roster.
  await assertFails(update(ref(staff, membership), { uid: staffUid, role: "staff", addedAt: 1 }));
  await assertFails(update(ref(staff, profile), { companyRole: "manager" }));
  await assertFails(update(ref(staff, profile), { role: "manager" }));
  await assertFails(set(ref(staff, `accounts/${staffUid}/role`), "manager"));
  for (const role of ["owner", "manager"]) {
    await assertFails(set(ref(staff, membership), { uid: staffUid, role }));
  }
  await assertFails(set(ref(manager, `${branchPath}/users/${branchManagerUid}/role`), "owner"));
});

test("a branch manager can take staff off the roster but not the owner", async () => {
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const uid = "short-lived-hire";
  const hire = testEnv.authenticatedContext(uid).database();
  await assertSucceeds(assignMember(manager, branchManagerUid, uid, "staff"));
  const rows = [`${branchPath}/users/${uid}`, `${companyId}/users/${uid}`, `accounts/${uid}`];
  for (const row of rows) assert.equal((await get(ref(hire, row))).val().role, "staff");
  await assertSucceeds(removeMember(manager, uid));
  for (const row of rows) assert.equal((await get(ref(hire, row))).exists(), false);
  await assertFails(removeMember(manager, managerUid));
  await assertFails(remove(ref(manager, `${branchPath}/users/${managerUid}`)));
  await assertFails(remove(ref(manager, `${companyId}/users/${managerUid}`)));
  await assertFails(remove(ref(manager, `accounts/${managerUid}`)));
});

test("devices cannot self-enroll or reactivate and branch members cannot read another branch", async () => {
  const outsider = testEnv.authenticatedContext(outsiderUid).database();
  const device = kiosk(enabledUid);
  const staff = testEnv.authenticatedContext(staffUid).database();
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const owner = testEnv.authenticatedContext(managerUid).database();
  await assertFails(enroll(outsider, outsiderUid, { name: "Forged" }));
  await assertFails(enroll(device, enabledUid, { name: "Self-enrollment" }));
  await assertSucceeds(enroll(manager, enabledUid, { name: "Counter" }));
  await assertSucceeds(enroll(manager, enabledUid, { isActive: false }));
  await assertFails(enroll(device, enabledUid));
  await assertFails(update(ref(device, `${branchPath}/kiosks/${enabledUid}`), { isActive: true }));
  await assertFails(get(ref(device, `${branchPath}/categories`)));
  await assertFails(update(ref(staff, `${companyId}/users/${staffUid}/branchIds`), {
    [otherBranchId]: true,
  }));
  await assertFails(get(ref(staff, `${companyId}/branches/${otherBranchId}/logs`)));
  await assertFails(get(ref(staff, `${companyId}/branches/${otherBranchId}/branchProfile`)));
  await assertFails(get(ref(manager, `${companyId}/branches/${otherBranchId}/inventory`)));
  await assertSucceeds(enroll(owner, "other-device", { branch: otherBranchId, name: "Other device" }));
  await assertFails(get(ref(staff, `${companyId}/branches/${otherBranchId}/kiosks/other-device`)));
  await assertFails(get(ref(staff, "kioskEnrollments/other-device")));
  await assertFails(get(ref(staff, `${companyId}/kioskEnrollments/other-device`)));
  await assertSucceeds(get(ref(staff, `${branchPath}/inventory`)));
  await assertSucceeds(get(ref(owner, `${companyId}/branches/${otherBranchId}/inventory`)));
});

test("clients can read stock but only the service can restock or edit its structure", async () => {
  const owner = testEnv.authenticatedContext(managerUid).database();
  await assertSucceeds(enroll(owner, enabledUid, { name: "Stock reader" }));
  const size = `${branchPath}/inventory/Drinks/coffee/sizes/Medium`;
  for (const uid of [staffUid, branchManagerUid, managerUid, enabledUid]) {
    const db = uid === enabledUid ? kiosk(uid) : testEnv.authenticatedContext(uid).database();
    assert.equal((await get(ref(db, `${size}/stock`))).val(), 5);
    await assertFails(update(ref(db, size), {
      stock: 7, currentStock: 7, lastUpdated: new Date().toISOString(), lastModifiedBy: uid,
    }));
    await assertFails(set(ref(db, `${size}/stock`), 1));
    await assertFails(set(ref(db, `${size}/threshold`), 1));
    await assertFails(update(ref(db, `${branchPath}/inventory/Drinks/coffee`), { threshold: 2 }));
    await assertFails(set(ref(db, `${branchPath}/inventory/Drinks/new-item`), { stock: 10 }));
  }
  const staff = testEnv.authenticatedContext(staffUid).database();
  await assertFails(set(ref(staff, `${branchPath}/appSettings/currency`), "USD"));
  assert.equal((await get(ref(owner, `${size}/stock`))).val(), 5);
});

test("the native mirror matches the reviewed web rules snapshot", () => {
  // The emulator loads a symlink to the mirror. Comparing those paths alone
  // cannot detect drift. Refresh this pin from E-Menu-Web with each rules sync.
  // Source: E-Menu-Web 3c0e67dee603348533c5bf180a0278ebc7a45da2.
  const gitText = rules.replaceAll("\r\n", "\n"); // Git may check out CRLF on Windows.
  assert.equal(createHash("sha256").update(gitText).digest("hex"),
    "60db4b962235f26b2278b2e8ef9f94f76a8f89841ed2e19bc7930886c9ddffb1");
  assert.equal(fs.readFileSync(new URL("../database.rules.json", import.meta.url), "utf8"), rules);
});

// ===== Analytics exclusions =====
//
// Excluding an order flags it as not counting toward the analytics roll-up. It
// is an accounting adjustment, not an edit to the order: the order stays in the
// ledger, the flag records who set it and why, and it can be lifted again.
//
// It lives in its own node rather than on the order itself. Writing it onto the
// order would mean relaxing the .write rule on /logs. Client writes to
// that ledger are denied; only the trusted order service creates records.

const exclusion = (orderId, uid) => ({
  excluded: true,
  reason: "Duplicate order",
  at: { ".sv": "timestamp" },
  by: uid,
});

test("a branch manager can flag an order out of the analytics roll-up", async () => {
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const owner = testEnv.authenticatedContext(managerUid).database();

  await assertSucceeds(set(ref(manager, `${branchPath}/analyticsExclusions/ORDER-1`), exclusion("ORDER-1", branchManagerUid)));
  await assertSucceeds(set(ref(owner, `${branchPath}/analyticsExclusions/ORDER-2`), exclusion("ORDER-2", managerUid)));

  // The flag can be lifted, which is what makes it safe to set.
  await assertSucceeds(remove(ref(manager, `${branchPath}/analyticsExclusions/ORDER-1`)));
});

test("staff can see the flags but not set them", async () => {
  const staff = testEnv.authenticatedContext(staffUid).database();
  const manager = testEnv.authenticatedContext(branchManagerUid).database();

  await assertSucceeds(get(ref(staff, `${branchPath}/analyticsExclusions`)));

  // Excluding flatters the numbers, so it stays with the roles that answer for them.
  await assertFails(set(ref(staff, `${branchPath}/analyticsExclusions/ORDER-3`), exclusion("ORDER-3", staffUid)));
  await assertFails(remove(ref(staff, `${branchPath}/analyticsExclusions/ORDER-1`)));

  // And the manager's own flag is still there afterwards, which is what makes the
  // denial above about permissions rather than about the node being empty.
  await assertSucceeds(set(ref(manager, `${branchPath}/analyticsExclusions/ORDER-1`), exclusion("ORDER-1", branchManagerUid)));
  await assertSucceeds(get(ref(staff, `${branchPath}/analyticsExclusions/ORDER-1`)));
});

test("an exclusion cannot be forged or left unattributed", async () => {
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const outsider = testEnv.authenticatedContext(outsiderUid).database();

  await assertFails(set(ref(outsider, `${branchPath}/analyticsExclusions/ORDER-4`), exclusion("ORDER-4", outsiderUid)));

  // `by` has to be the writer, so an exclusion always names the account that
  // decided it rather than whatever the client felt like putting there.
  await assertFails(set(ref(manager, `${branchPath}/analyticsExclusions/ORDER-5`), {
    excluded: true,
    reason: "Duplicate order",
    at: { ".sv": "timestamp" },
    by: managerUid,
  }));
  await assertFails(set(ref(manager, `${branchPath}/analyticsExclusions/ORDER-6`), {
    excluded: true,
    reason: "",
    at: { ".sv": "timestamp" },
    by: branchManagerUid,
  }));
  await assertFails(set(ref(manager, `${branchPath}/analyticsExclusions/ORDER-7`), {
    excluded: true,
    by: branchManagerUid,
  }));
  await assertFails(set(ref(manager, `${branchPath}/analyticsExclusions/ORDER-8`), {
    reason: "Duplicate order",
    at: { ".sv": "timestamp" },
    by: branchManagerUid,
  }));
});

test("exclusions cannot be set from outside the branch that owns the order", async () => {
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const staff = testEnv.authenticatedContext(staffUid).database();

  // A branch manager has no standing in the branch next door: they run one
  // branch, and the neighbouring one has a different ownerUid and no managerUid
  // pointing at them.
  await assertFails(set(
    ref(manager, `${companyId}/branches/${otherBranchId}/analyticsExclusions/ORDER-9`),
    exclusion("ORDER-9", branchManagerUid)
  ));
  await assertFails(set(
    ref(staff, `${companyId}/branches/${otherBranchId}/analyticsExclusions/ORDER-9`),
    exclusion("ORDER-9", staffUid)
  ));

  // Neither of them can reach into a company they are not part of.
  await assertFails(set(
    ref(staff, `${companyId}/branches/${branchId}/analyticsExclusions/ORDER-9-own`),
    exclusion("ORDER-9-own", staffUid)
  ));
});

test("new companies bootstrap only through an owner-claimed profile", async () => {
  const stranger = testEnv.authenticatedContext(outsiderUid).database();
  const unclaimed = "company-nobody-has-claimed";
  await assertFails(set(
    ref(stranger, `${unclaimed}/branches/branch-x/analyticsExclusions/A`),
    exclusion("A", outsiderUid)
  ));
  await assertSucceeds(set(ref(stranger, `${unclaimed}/companyProfile`), {
    companyId: unclaimed, companyName: 'New Company',
    ownerUids: { [outsiderUid]: true },
  }));
  await assertFails(set(
    ref(stranger, `${companyId}/branches/${branchId}/analyticsExclusions/A`),
    exclusion("A", outsiderUid)
  ));
});

test("flagging an order leaves the order record itself untouched", async () => {
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const id = "123e4567-e89b-12d3-a456-426614174020";
  const logsPath = `${branchPath}/logs`;

  await testEnv.withSecurityRulesDisabled(async (context) => {
    await set(ref(context.database(), `${logsPath}/${id}`), validOrder(companyKioskUid, id));
  });

  // The point of the separate node: the adjustment succeeds without the order
  // becoming writable. Both halves are asserted, because a change that made the
  // second one pass would be the wrong fix.
  await assertSucceeds(set(ref(manager, `${branchPath}/analyticsExclusions/${id}`), exclusion(id, branchManagerUid)));
  await assertFails(update(ref(manager, `${logsPath}/${id}`), { total: 1 }));
  await assertFails(update(ref(manager, `${logsPath}/${id}`), { analyticsExcluded: true }));
});

// ===== Kiosk management =====

test("an active branch registration alone does not authorize a legacy device", async () => {
  const uid = "legacy-device";
  await testEnv.withSecurityRulesDisabled(async context => {
    await set(ref(context.database(), `${branchPath}/kiosks/${uid}`), {
      kioskUid: uid, name: "Legacy", isActive: true,
    });
  });
  const device = kiosk(uid);
  for (const path of ["categories", "inventory", "appSettings"]) {
    await assertFails(get(ref(device, `${branchPath}/${path}`)));
  }
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  await assertSucceeds(enroll(manager, uid, { isActive: false }));
  assert.equal((await get(ref(device, `kioskEnrollments/${uid}`))).val().isActive, false);
});

const newKioskUid = "branch-manager-enrolled-kiosk";

test("a manager can enroll a kiosk but cannot create or toggle only one record", async () => {
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const row = ref(manager, `${branchPath}/kiosks/${newKioskUid}`);
  const pointer = ref(manager, `kioskEnrollments/${newKioskUid}`);
  const name = "Front Counter";
  const now = { ".sv": "timestamp" };
  await assertFails(set(row, {
    kioskUid: newKioskUid, name, isActive: true, registeredAt: now, lastActiveAt: now,
  }));
  await assertFails(set(pointer, { companyId, branchId, isActive: true, updatedAt: now }));
  await assertSucceeds(enroll(manager, newKioskUid, { name }));
  await assertFails(update(row, { isActive: false }));
  await assertFails(update(pointer, { isActive: false }));
  assert.equal((await get(row)).val().isActive, true);
  await assertSucceeds(get(ref(kiosk(newKioskUid), `${branchPath}/categories`)));
});

test("staff cannot register or disable a kiosk", async () => {
  const staff = testEnv.authenticatedContext(staffUid).database();
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const registration = { name: "Front Counter" };
  await assertFails(enroll(staff, newKioskUid, registration));
  await assertSucceeds(enroll(manager, newKioskUid, registration));
  await assertFails(enroll(staff, newKioskUid, { isActive: false }));
  await assertFails(update(ref(staff, `${branchPath}/kiosks/${newKioskUid}`), { isActive: false }));
  await assertFails(update(ref(staff, `kioskEnrollments/${newKioskUid}`), { isActive: false }));
  await assertSucceeds(get(ref(kiosk(newKioskUid), `${branchPath}/categories`)));
});

test("a branch manager cannot register a kiosk into another branch", async () => {
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const owner = testEnv.authenticatedContext(managerUid).database();
  const registration = { branch: otherBranchId, name: "Other counter" };
  await assertFails(enroll(manager, newKioskUid, registration));
  await assertSucceeds(enroll(owner, newKioskUid, registration));
  await assertFails(enroll(manager, newKioskUid, { name: "Already assigned" }));
  const pointer = await get(ref(kiosk(newKioskUid), `kioskEnrollments/${newKioskUid}`));
  assert.equal(pointer.val().branchId, otherBranchId);
});

test("a manager can revoke and restore access without losing the device registration", async () => {
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const uid = "toggle-target-kiosk";
  const row = ref(manager, `${branchPath}/kiosks/${uid}`);
  await assertSucceeds(enroll(manager, uid, { name: "Toggle Target" }));
  const original = (await get(row)).val();
  for (const isActive of [false, true]) {
    await assertSucceeds(enroll(manager, uid, { isActive }));
    const device = kiosk(uid);
    const pointer = (await get(ref(device, `kioskEnrollments/${uid}`))).val();
    const current = (await get(row)).val();
    assert.equal(current.isActive, isActive);
    assert.equal(pointer.isActive, isActive);
    assert.equal(pointer.branchId, branchId);
    assert.equal(current.name, original.name);
    assert.equal(current.registeredAt, original.registeredAt);
    const read = get(ref(device, `${branchPath}/categories`));
    if (isActive) assert.equal((await read).exists(), true);
    else await assertFails(read);
    // Checkout goes through the trusted service, even while the device is active.
    const order = validOrder(uid);
    await assertFails(set(ref(device, `${branchPath}/logs/${order.orderId}`), order));
  }
});

test('staff can patch availability without gaining menu editing access', async () => {
  const db = testEnv.authenticatedContext(staffUid).database();
  const item = ref(db, `${companyId}/branches/${branchId}/categories/Drinks/coffee`);
  await assertSucceeds(update(item, { available: false, manualUnavailable: true }));
  await assertSucceeds(update(item, { available: true, manualUnavailable: false }));
  await assertFails(update(item, { price: 1, available: false }));
  await assertFails(remove(item));
  await assertFails(update(ref(db, `${companyId}/branches/${branchId}/categories/Drinks/new`), { available: true, manualUnavailable: false }));
  await assertFails(update(ref(db, `${companyId}/branches/${otherBranchId}/categories/Drinks/coffee`), { available: false }));
});

test("legacy plan metadata updates are atomic and cannot change the protected entitlement", async () => {
  const owner = testEnv.authenticatedContext(managerUid).database();
  const workspacePath = `${companyId}/users/${managerUid}/workspace`;
  const profilePath = `${branchPath}/branchProfile`;
  const entitlementPath = `billingEntitlements/${companyId}/${branchId}`;
  const read = async path => (await assertSucceeds(get(ref(owner, path)))).val();
  const free = { plan: "free", subscriptionStatus: "inactive", trialEndsAt: null };
  const trial = { plan: "subscription", subscriptionStatus: "trialing", trialEndsAt: Date.now() + 86400000 };
  await assertSucceeds(update(ref(owner, workspacePath), free));
  const originalHome = await read(workspacePath);
  const originalProfile = await read(profilePath);
  const resources = ["categories", "inventory", "logs", "users", "analytics", "deletedLogs",
    "inventoryHistory", "menuLogs", "kiosks", "appSettings"];
  const paths = [entitlementPath, ...resources.map(key => `${branchPath}/${key}`)];
  const readOperations = () => Promise.all(paths.map(read));
  const before = await readOperations();

  for (const invalid of [
    { [`${profilePath}/branchId`]: "wrong-branch" },
    { [`${entitlementPath}/plan`]: "premium" },
  ]) {
    await assertFails(update(ref(owner), { [`${workspacePath}/plan`]: trial.plan, ...invalid }));
    assert.deepEqual(await read(workspacePath), originalHome);
    assert.deepEqual(await read(profilePath), originalProfile);
    assert.deepEqual(await readOperations(), before);
  }

  for (const [billing, attempted] of [[trial, free], [free, trial]]) {
    const changes = {};
    for (const [field, value] of Object.entries(billing)) {
      changes[`${workspacePath}/${field}`] = value;
      changes[`${profilePath}/${field}`] = value;
    }
    await assertSucceeds(update(ref(owner), changes));
    const profile = await read(profilePath);
    const workspace = await read(workspacePath);
    for (const [field, value] of Object.entries(billing)) {
      assert.equal(profile[field] ?? null, value);
      assert.equal(workspace[field] ?? null, value);
    }
    for (const uid of [branchManagerUid, staffUid]) {
      const member = testEnv.authenticatedContext(uid).database();
      await assertFails(update(ref(member), {
        [`${profilePath}/plan`]: attempted.plan, [`${workspacePath}/plan`]: attempted.plan,
      }));
      assert.deepEqual(await read(profilePath), profile);
      assert.deepEqual(await read(workspacePath), workspace);
    }
    assert.deepEqual(await readOperations(), before);
  }
});

test('protected trial can be created once and personal billing cannot grant access', async () => {
  const owner = testEnv.authenticatedContext(managerUid).database();
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const path = `billingEntitlements/${companyId}/${branchId}`;
  await assertSucceeds(get(ref(manager, path)));
  await assertFails(update(ref(owner, path), { plan: 'premium', periodEndAt: Date.now() + 86400000 }));
  await assertFails(remove(ref(owner, path)));
  await assertFails(update(ref(manager, path), { plan: 'premium' }));
  await assertSucceeds(update(ref(owner, `${companyId}/users/${managerUid}/workspace`), {
    plan: 'subscription', subscriptionStatus: 'active',
  }));
  assert.equal((await get(ref(owner, path))).val().plan, 'basic');
});

test('expired branch is readable but rejects all operational writes atomically', async () => {
  const owner = testEnv.authenticatedContext(managerUid).database();
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const staff = testEnv.authenticatedContext(staffUid).database();
  const device = kiosk(enabledUid);
  const id = '123e4567-e89b-12d3-a456-426614174099';
  await assertSucceeds(enroll(manager, enabledUid, { name: "Device" }));
  await testEnv.withSecurityRulesDisabled(async context => {
    await update(ref(context.database(), `billingEntitlements/${companyId}/${branchId}`), { periodEndAt: 1 });
  });
  const stockPath = `${branchPath}/inventory/Drinks/coffee/sizes/Medium/stock`;
  const stockBefore = (await get(ref(owner, stockPath))).val();
  await assertSucceeds(get(ref(staff, `${branchPath}/categories`)));
  await assertSucceeds(get(ref(manager, `${branchPath}/logs`)));
  await assertFails(update(ref(staff, `${branchPath}/categories/Drinks/coffee`), { available: false }));
  await assertFails(set(ref(manager, `${branchPath}/categories/Drinks/new`), { name: 'New', price: 1 }));
  await assertFails(set(ref(owner, `${branchPath}/appSettings/backgroundTheme`), 'Dark'));
  await assertFails(update(ref(owner, branchPath), { categories: { Drinks: { hacked: { name: 'Hacked' } } } }));
  await assertFails(update(ref(device), {
    [`${branchPath}/logs/${id}`]: validOrder(enabledUid, id),
    [stockPath]: stockBefore - 1,
  }));
  assert.equal((await get(ref(owner, `${branchPath}/logs/${id}`))).exists(), false);
  assert.equal((await get(ref(owner, stockPath))).val(), stockBefore);
  // Expiry must not prevent an administrator from revoking a lost device.
  await assertSucceeds(enroll(manager, enabledUid, { isActive: false }));
  await assertFails(enroll(manager, enabledUid));
  assert.equal((await get(ref(device, `kioskEnrollments/${enabledUid}`))).val().isActive, false);
});

test('owner receives exactly one protected Starter trial for a new branch', async () => {
  const owner = testEnv.authenticatedContext(managerUid).database();
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const newBranch = 'branch-new-trial';
  const path = `billingEntitlements/${companyId}/${newBranch}`;
  await testEnv.withSecurityRulesDisabled(async context => {
    await set(ref(context.database(), `${companyId}/branches/${newBranch}/branchProfile`), {
      branchId: newBranch, ownerUid: managerUid, name: 'Trial branch',
    });
  });
  const trial = {
    companyId, branchId: newBranch, ownerUid: managerUid,
    plan: 'starter', subscriptionStatus: 'trialing',
    periodStartAt: { '.sv': 'timestamp' }, trialStartedAt: { '.sv': 'timestamp' },
    periodEndAt: Date.now() + 14 * 86400000,
  };
  await assertFails(set(ref(manager, path), trial));
  await assertFails(set(ref(owner, path), { ...trial, plan: 'premium' }));
  await assertFails(set(ref(owner, path), { ...trial, periodEndAt: Date.now() + 30 * 86400000 }));
  await assertSucceeds(set(ref(owner, path), trial));
  await assertFails(set(ref(owner, path), trial));
  await assertFails(remove(ref(owner, path)));
});

test('a future timestamp with inactive status cannot authorize writes', async () => {
  const owner = testEnv.authenticatedContext(managerUid).database();
  await testEnv.withSecurityRulesDisabled(async context => {
    await update(ref(context.database(), `billingEntitlements/${companyId}/${branchId}`), {
      subscriptionStatus: 'inactive', periodEndAt: Date.now() + 86400000,
    });
  });
  await assertFails(set(ref(owner, `${branchPath}/appSettings/backgroundTheme`), 'Dark'));
});


test('payment credentials and provider records are server-only', async () => {
  const owner = testEnv.authenticatedContext(managerUid).database();
  const manager = testEnv.authenticatedContext(branchManagerUid).database();
  const device = kiosk(enabledUid);
  for (const db of [owner, manager, device]) {
    await assertFails(get(ref(db, `paymentMerchantConnections/${companyId}`)));
    await assertFails(set(ref(db, 'paymentIntentIndex/pi_test'), { companyId, branchId, orderId: 'x' }));
    await assertFails(get(ref(db, 'paymentReservationIndex/order-test')));
    await assertFails(get(ref(db, 'paymentCheckoutSecrets/order-test')));
    await assertFails(set(ref(db, 'paymentCheckoutSecrets/order-test'), { qrImage: 'secret' }));
    await assertFails(get(ref(db, `paymentRefunds/${companyId}/${branchId}/order-test`)));
    await assertFails(set(ref(db, 'paymentWebhookEvents/evt_test'), { receivedAt: Date.now() }));
    for (const path of ['paymentSandboxConnections', 'paymentOnboardingEmails', 'paymentAccountBindings',
      'paymentOnboardingJobs', 'paymentOnboardingEvents', 'paymentOnboardingConfig']) {
      await assertFails(get(ref(db, `${path}/live/${companyId}`)));
      await assertFails(set(ref(db, `${path}/live/${companyId}`), { status: 'ready' }));
    }
  }
});

test('lifecycle metadata and private jobs cannot be forged by owners or staff', async () => {
  const owner = testEnv.authenticatedContext(managerUid).database();
  const staff = testEnv.authenticatedContext(staffUid).database();
  await assertFails(set(ref(owner, `${branchPath}/lifecycle`), { status: 'active' }));
  await assertFails(set(ref(staff, `${branchPath}/lifecycle/status`), 'active'));
  await assertFails(set(ref(owner, 'lifecycleMaintenance/enabled'), false));
  await assertFails(get(ref(owner, 'lifecycleExports')));
});

test('closing branch stays readable but owner manager and staff cannot write', async () => {
  await testEnv.withSecurityRulesDisabled(async ctx => {
    await set(ref(ctx.database(), `${branchPath}/lifecycle`), { status: 'closing', deleteAt: Date.now() + 10000 });
  });
  for (const uid of [managerUid, branchManagerUid, staffUid]) {
    const db = testEnv.authenticatedContext(uid).database();
    await assertSucceeds(get(ref(db, `${branchPath}/categories`)));
    await assertFails(update(ref(db, `${branchPath}/categories/Drinks/coffee`), { available: false }));
    await assertFails(update(ref(db, `${branchPath}/inventory/Drinks/coffee/sizes/Medium`), { stock: 4, lastModifiedBy: uid }));
    await assertFails(set(ref(db, `${branchPath}/lifecycle/status`), 'active'));
  }
});

test('cancelled entitlement rejects operational writes and cannot be restarted by owner', async () => {
  await testEnv.withSecurityRulesDisabled(async ctx => {
    await update(ref(ctx.database(), `billingEntitlements/${companyId}/${branchId}`), { subscriptionStatus: 'cancelled' });
  });
  const db = testEnv.authenticatedContext(managerUid).database();
  await assertSucceeds(get(ref(db, `${branchPath}/inventory`)));
  await assertFails(update(ref(db, `${branchPath}/categories/Drinks/coffee`), { available: false }));
  await assertFails(update(ref(db, `billingEntitlements/${companyId}/${branchId}`), { subscriptionStatus: 'trialing' }));
});

test('maintenance stops writes and tombstones block branch recreation', async () => {
  const db = testEnv.authenticatedContext(managerUid).database();
  await testEnv.withSecurityRulesDisabled(async ctx => {
    await set(ref(ctx.database(), 'lifecycleMaintenance/enabled'), true);
  });
  await assertFails(update(ref(db, `${branchPath}/categories/Drinks/coffee`), { available: false }));
  await testEnv.withSecurityRulesDisabled(async ctx => {
    await remove(ref(ctx.database(), 'lifecycleMaintenance'));
    await set(ref(ctx.database(), `deletionTombstones/${companyId}/${branchId}`), { deletedAt: Date.now() });
  });
  await assertFails(update(ref(db, `${branchPath}/branchProfile`), { branchName: 'Recreate' }));
});

test('AI control leases and request tracking are never client-readable or writable', async () => {
  for (const uid of [managerUid, branchManagerUid, staffUid, outsiderUid]) {
    const db = testEnv.authenticatedContext(uid).database();
    for (const path of ['aiControls', `aiUsage/${companyId}/${branchId}`, `aiRequests/${companyId}/${branchId}`]) {
      await assertFails(get(ref(db, path)));
      await assertFails(set(ref(db, path), { count: 0 }));
    }
  }
});
