import assert from 'node:assert/strict';
import test from 'node:test';
import { initializeApp, deleteApp } from 'firebase/app';
import { connectAuthEmulator, getAuth, signInAnonymously } from 'firebase/auth';
import { connectDatabaseEmulator, getDatabase, goOffline, onValue, ref, set, update } from 'firebase/database';
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';

const projectId = 'demo-menu-kiosk';
const namespace = `${projectId}-default-rtdb`;
const databaseURL = `https://${namespace}.firebaseio.com`;

// Use a real anonymous Auth emulator token, not the rules suite's synthetic claims.
test('a registered device sees only its branch and loses live catalog access on revocation',
  { timeout: 20000 }, async t => {
    assert.equal(process.env.FIREBASE_AUTH_EMULATOR_HOST, '127.0.0.1:9099');
    assert.equal(process.env.FIREBASE_DATABASE_EMULATOR_HOST, '127.0.0.1:9000');
    const env = await initializeTestEnvironment({ projectId });
    t.after(() => env.cleanup());
    const app = initializeApp({ projectId, databaseURL, apiKey: 'demo-only' });
    const auth = getAuth(app);
    connectAuthEmulator(auth, 'http://127.0.0.1:9099', { disableWarnings: true });
    const db = getDatabase(app);
    connectDatabaseEmulator(db, '127.0.0.1', 9000);
    t.after(async () => {
      goOffline(db);
      await auth.signOut();
      await deleteApp(app);
    });
    const { user: { uid } } = await signInAnonymously(auth);
    const branch = 'company-demo/branches/branch-test';
    const pointer = `kioskEnrollments/${uid}`;
    const registration = `${branch}/kiosks/${uid}`;
    const seed = values => env.withSecurityRulesDisabled(context =>
      update(ref(context.database(databaseURL)), values));
    const read = path => new Promise((resolve, reject) =>
      onValue(ref(db, path), snapshot => resolve(snapshot.val()), reject, { onlyOnce: true }));

    assert.equal(await read(pointer), null);
    await assert.rejects(read(`${branch}/categories`), /permission_denied/i);
    await assert.rejects(set(ref(db, registration), { isActive: true }), /permission_denied/i);
    await seed({
      [pointer]: { companyId: 'company-demo', branchId: 'branch-test', isActive: true },
      [registration]: { kioskUid: uid, isActive: true },
      [`${branch}/categories/Drinks/tea`]: { name: 'Jasmine tea', price: 90 },
      [`${branch}/inventory/Drinks/tea/sizes/Medium/stock`]: 3,
    });
    assert.equal((await read(pointer)).branchId, 'branch-test');
    await assert.rejects(read('kioskEnrollments/another-device'), /permission_denied/i);
    for (const path of ['categories', 'inventory']) {
      await assert.rejects(read(`company-demo/branches/branch-other/${path}`), /permission_denied/i);
    }
    const cancellations = [];
    for (const [path, expected] of [['categories/Drinks/tea/name', 'Jasmine tea'],
      ['inventory/Drinks/tea/sizes/Medium/stock', 3]]) {
      const { promise, resolve } = Promise.withResolvers();
      cancellations.push(promise);
      const first = await new Promise((accept, reject) => {
        const stop = onValue(ref(db, `${branch}/${path}`), snapshot => accept(snapshot.val()),
          error => { reject(error); resolve(error.code); });
        t.after(stop);
      });
      assert.equal(first, expected);
    }
    await seed({ [`${registration}/isActive`]: false, [`${pointer}/isActive`]: false });
    assert.deepEqual(await Promise.all(cancellations), ['PERMISSION_DENIED', 'PERMISSION_DENIED']);
    assert.equal((await read(pointer)).isActive, false);
  });
