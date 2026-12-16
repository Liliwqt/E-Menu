"""Run the pinned E-Menu-Web orders route only, never its production app/lifespan."""

import os
import socket
import subprocess
import sys
from threading import Thread

sys.dont_write_bytecode = True


def main():
    # No fallback to a cloud project, an ambient service account or a proxy.
    required = {
        "GCLOUD_PROJECT": "demo-menu-kiosk",
        "FIREBASE_AUTH_EMULATOR_HOST": "127.0.0.1:9099",
        "FIREBASE_DATABASE_EMULATOR_HOST": "127.0.0.1:9000",
    }
    for key, value in required.items():
        if os.environ.get(key) != value:
            raise SystemExit(f"Require {key}={value} from firebase emulators:exec")
    command_env = os.environ.copy()
    os.environ["NO_PROXY"] = os.environ["no_proxy"] = "127.0.0.1,localhost"
    os.environ["NETRC"] = os.devnull

    import firebase_admin
    import uvicorn
    from fastapi import Depends, FastAPI, HTTPException
    from fastapi.responses import Response
    from firebase_admin import db
    from google.auth.credentials import AnonymousCredentials
    from touchorders_core.api.auth import FirebaseIdentityVerifier
    from touchorders_core.api.orders import FirebaseOrderService
    from touchorders_core.api.routes.orders import OrderRequest, router
    from contract import check_orders

    firebase_admin.initialize_app(AnonymousCredentials(), {
        "projectId": "demo-menu-kiosk",
        "databaseURL": "http://127.0.0.1:9000/?ns=demo-menu-kiosk-default-rtdb",
        "httpTimeout": 10,
    })
    app = FastAPI(openapi_url=None)
    app.state.identity_verifier = FirebaseIdentityVerifier()
    app.state.order_service = FirebaseOrderService(db)

    scope = ("company-contract", "branch-contract")

    def counter_fixture(body: OrderRequest):
        if ((body.companyId, body.branchId) != scope or body.paymentMethod != "COUNTER"
                or body.manualQrRevision is not None):
            raise HTTPException(400, "Only disposable Pay at Counter fixtures are allowed")

    app.include_router(router, dependencies=[Depends(counter_fixture)])

    @app.middleware("http")
    async def simulate_lost_receipt(request, call_next):
        response = await call_next(request)
        # Only the emulator test runner can arm this fault, never the order payload.
        if response.status_code == 200:
            drop = db.reference("checkoutFixture/dropNextReceipt")
            if drop.get() is True:
                drop.delete()
                return Response(status_code=503)
        return response

    # Bind before sending any credentials, so a port conflict cannot redirect a test.
    with socket.create_server(("127.0.0.1", 8765)) as listener:
        server = uvicorn.Server(uvicorn.Config(app, access_log=False, log_level="warning"))
        thread = Thread(target=server.run, kwargs={"sockets": [listener]}, daemon=True)
        thread.start()
        try:
            check_orders()
            print("Local /api/orders checks passed", flush=True)
            if sys.argv[1:]:
                scope = ("company-demo", "branch-test")
                return subprocess.run(sys.argv[1:], env=command_env).returncode
        finally:
            server.should_exit = True
            thread.join(timeout=10)


if __name__ == "__main__":
    sys.exit(main())
