"""Black-box checks for the disposable Pay at Counter HTTP endpoint."""

from time import time
from uuid import uuid4

import httpx
from firebase_admin import auth, db

ORDER = {
    "companyId": "company-contract", "branchId": "branch-contract",
    "orderId": "afe321dc-b940-4523-a49c-403b734241ad",
    "customerName": "Demo", "paymentMethod": "COUNTER", "expectedTotal": 110,
    "items": [{"categoryId": "Drinks", "itemId": "tea", "size": "Large",
               "quantity": 1, "expectedUnitPrice": 110}],
}


def check_orders():
    with httpx.Client(trust_env=False, timeout=10) as client:
        def post(case, expected, token=None, **changes):
            headers = {"Authorization": f"Bearer {token}"} if token else {}
            response = client.post("http://127.0.0.1:8765/api/orders", headers=headers, json=ORDER | changes)
            if response.status_code != expected:
                raise AssertionError(f"{case}: expected HTTP {expected}, received {response.status_code}")
            return response.json() if response.content else None

        post("missing ID token", 401)
        post("malformed token", 401, "not-an-id-token")
        signup = client.post(
            "http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts:signUp?key=demo-only",
            json={"returnSecureToken": True},
        )
        signup.raise_for_status()
        token, uid = signup.json()["idToken"], signup.json()["localId"]
        post("unregistered device", 403, token)
        post("manual payment disabled", 400, token, paymentMethod="MANUAL_QR")
        post("non-fixture scope", 400, token, branchId="branch-other")
        post("forged source", 422, token, orderSource="ios")

        pointer = db.reference(f"kioskEnrollments/{uid}")
        branch = db.reference("company-contract/branches/branch-contract")
        plan = db.reference("billingEntitlements/company-contract/branch-contract")
        pointer.set({"companyId": "company-contract", "branchId": "branch-contract", "isActive": True})
        expires = int(time() * 1000) + 60_000
        plan.set({"plan": "basic", "subscriptionStatus": "active", "periodEndAt": expires})
        branch.set({
            "kiosks": {uid: {"isActive": True, "devicePlatform": "ios"}},
            "categories": {"Drinks": {"tea": {"name": "Tea", "price": 90, "sizes": {"Large": 20}}}},
            "inventory": {"Drinks": {"tea": {"sizes": {"Large": {"stock": 2}}}}},
        })
        for case, field, blocked, restored in [
            ("inactive registration", branch.child(f"kiosks/{uid}/isActive"), False, True),
            ("revoked pointer", pointer.child("isActive"), False, True),
            ("other branch", pointer.child("branchId"), "branch-test", "branch-contract"),
            ("closing branch", branch.child("lifecycle/status"), "closing", "active"),
            ("expired plan", plan.child("periodEndAt"), 1, expires),
            ("cancelled plan", plan.child("subscriptionStatus"), "cancelled", "active"),
        ]:
            field.set(blocked)
            post(case, 403, token)
            field.set(restored)

        price = branch.child("categories/Drinks/tea/price")
        price.set(95)
        post("stale menu price", 409, token)
        price.set(90)
        post("tampered total", 409, token, expectedTotal=1)
        post("unknown size", 409, token, items=[ORDER["items"][0] | {"size": "Small"}])

        post("forged platform", 422, token, devicePlatform="android")
        receipt = post("active device and current cart", 200, token)
        if receipt != {"orderId": ORDER["orderId"], "orderNumber": "AFE321DC", "total": 110,
                       "paymentStatus": "PAY_AT_COUNTER", "duplicate": False}:
            raise AssertionError("Expected an unpaid Pay at Counter receipt for the submitted order")
        branch.child(f"kiosks/{uid}/devicePlatform").set("android")
        if post("same ID retry", 200, token) != receipt | {"duplicate": True}:
            raise AssertionError("Retry must return the original receipt, marked duplicate")
        first = branch.child(f"logs/{ORDER['orderId']}").get()
        if first.get("devicePlatform") != "ios" or first["orderSource"] != "android_kiosk":
            raise AssertionError("Retry must preserve the original registration platform and ledger protection")
        # Lose a committed response, then recover even though the last unit is gone.
        last_id = str(uuid4())
        db.reference("checkoutFixture/dropNextReceipt").set(True)
        post("lost receipt", 503, token, orderId=last_id)
        recovered = post("recover last unit", 200, token, orderId=last_id)
        if recovered["duplicate"] is not True or recovered["orderId"] != last_id:
            raise AssertionError("Only a duplicate of the committed order can recover the receipt")
        logs = branch.child("logs").get()
        if len(logs) != 2 or logs[last_id].get("devicePlatform") != "android":
            raise AssertionError("Expected exactly two orders attributed at commit")
        if branch.child("inventory/Drinks/tea/sizes/Large/stock").get() != 0:
            raise AssertionError("Expected one stock deduction per order")
        post("sold out", 409, token, orderId=str(uuid4()))

        # A previously valid ID token must not bypass check_revoked on a retry.
        auth.update_user(uid, disabled=True)
        post("disabled account retry", 401, token)
