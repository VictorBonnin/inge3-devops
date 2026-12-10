#!/usr/bin/env python3
"""Portable commands used by students and by the course documentation."""

from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import time
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
CAR_SERVICE = ROOT / "apps" / "car-rental-service"
INSURANCE_SERVICE = ROOT / "apps" / "insurance-service"
JAVA_SERVICES = (CAR_SERVICE, INSURANCE_SERVICE)
PRICING_SERVICE = ROOT / "apps" / "pricing-service"
GRADLE_IMAGE = (
    "gradle:8.14-jdk17@sha256:"
    "a9ead09d1462d8c4ae77554f63200a0088c687e2edb628071537bb84ceaf71fe"
)
ADMIN_HEADERS = {"X-Admin-Token": os.getenv("ADMIN_TOKEN", "local-dev-only")}
WORKFLOWS = ROOT / ".github" / "workflows"

ACTION_SHA = re.compile(r"^[0-9a-f]{40}$")
IMAGE_DIGEST = re.compile(r"@sha256:[0-9a-f]{64}(?:\s|$)")


def run(command: list[str], *, cwd: Path = ROOT) -> None:
    print(f"+ {' '.join(command)}", flush=True)
    subprocess.run(command, cwd=cwd, check=True)


def gradle_command() -> list[str]:
    if os.name == "nt":
        return ["cmd", "/c", "gradlew.bat"]
    return ["./gradlew"]


def gradle(service: Path, *tasks: str) -> None:
    """Run Gradle locally, or in the pinned JDK 17 image when COURSE_GRADLE_DOCKER=1.

    The Docker mode helps when the host JDK is newer than Gradle 8.14 supports.
    """
    if os.getenv("COURSE_GRADLE_DOCKER") == "1":
        require_command("docker")
        workdir = "/work/" + service.relative_to(ROOT).as_posix()
        run(
            [
                "docker",
                "run",
                "--rm",
                "-v",
                "rental-gradle-cache:/home/gradle/.gradle",
                "-v",
                f"{ROOT}:/work",
                "-w",
                workdir,
                GRADLE_IMAGE,
                "gradle",
                "--no-daemon",
                *tasks,
            ]
        )
    else:
        run([*gradle_command(), *tasks], cwd=service)


def test_java() -> None:
    for service in JAVA_SERVICES:
        gradle(service, "clean", "test")


def test_python() -> None:
    run([sys.executable, "-m", "pytest"], cwd=PRICING_SERVICE)
    run(
        [
            sys.executable,
            "-m",
            "unittest",
            "discover",
            "-s",
            "tests",
            "-p",
            "test_course.py",
        ]
    )


def test() -> None:
    test_java()
    test_python()


def lint_java() -> None:
    for service in JAVA_SERVICES:
        gradle(service, "checkstyleMain", "checkstyleTest")


def lint_python() -> None:
    targets = ["app", "tests", "../../scripts/course.py", "../../tests"]
    run([sys.executable, "-m", "ruff", "check", *targets], cwd=PRICING_SERVICE)
    run(
        [sys.executable, "-m", "ruff", "format", "--check", "app", "tests"],
        cwd=PRICING_SERVICE,
    )


def lint() -> None:
    lint_java()
    lint_python()


def supply_chain_policy() -> None:
    errors: list[str] = []
    workflows = sorted([*WORKFLOWS.glob("*.yml"), *WORKFLOWS.glob("*.yaml")])

    for workflow in workflows:
        for line_number, line in enumerate(
            workflow.read_text(encoding="utf-8").splitlines(), start=1
        ):
            stripped = line.strip()
            if not stripped.startswith("uses:"):
                continue
            reference = stripped.removeprefix("uses:").split("#", maxsplit=1)[0].strip()
            if reference.startswith("./"):
                continue
            if "@" not in reference or not ACTION_SHA.fullmatch(
                reference.rsplit("@", 1)[1]
            ):
                errors.append(
                    f"{workflow.relative_to(ROOT)}:{line_number}: action not pinned to a SHA"
                )

    for dockerfile in sorted((ROOT / "apps").glob("*/Dockerfile")):
        for line_number, line in enumerate(
            dockerfile.read_text(encoding="utf-8").splitlines(), start=1
        ):
            if line.strip().upper().startswith("FROM ") and not IMAGE_DIGEST.search(
                line
            ):
                errors.append(
                    f"{dockerfile.relative_to(ROOT)}:{line_number}: "
                    "base image not pinned to a digest"
                )

    if errors:
        raise RuntimeError("Supply-chain policy failed:\n" + "\n".join(errors))
    print("OK supply-chain policy")


def verify() -> None:
    test()
    lint()
    supply_chain_policy()


def compose_up() -> None:
    require_command("docker")
    run(["docker", "compose", "up", "--build", "--detach", "--wait"])


def compose_down() -> None:
    require_command("docker")
    run(["docker", "compose", "down"])


def wait_for(url: str, *, timeout_seconds: int = 45) -> None:
    deadline = time.monotonic() + timeout_seconds
    last_error: Exception | None = None

    while time.monotonic() < deadline:
        try:
            with urlopen(url, timeout=3) as response:
                if 200 <= response.status < 300:
                    print(f"OK {url}")
                    return
        # A process can accept a TCP connection just before its HTTP server is
        # ready and reset that connection while it finishes starting. Treat
        # every transport-level OS error as transient until the deadline.
        except OSError as error:
            last_error = error
        time.sleep(1)

    raise RuntimeError(f"Service unavailable at {url}: {last_error}")


def smoke() -> None:
    wait_for("http://localhost:8080/health")
    wait_for("http://localhost:8080/cars")
    wait_for("http://localhost:8000/health")
    wait_for("http://localhost:8081/health")

    with urlopen(
        "http://localhost:8080/cars/ABC123/quote?days=3", timeout=5
    ) as response:
        quote = json.load(response)
    if quote.get("total") != 120.0 or quote.get("currency") != "EUR":
        raise RuntimeError(f"Unexpected inter-service response: {quote}")
    print("OK Java to Python pricing call")


def integration() -> None:
    smoke()
    run([sys.executable, "tests/integration/test_inter_service.py"])
    run([sys.executable, "tests/integration/test_event_flow.py"])


def http_json(method: str, url: str, body: object | None = None) -> tuple[int, dict]:
    data = json.dumps(body).encode() if body is not None else None
    request = Request(url, data=data, method=method)
    request.add_header("Content-Type", "application/json")
    for name, value in ADMIN_HEADERS.items():
        request.add_header(name, value)
    try:
        with urlopen(request, timeout=10) as response:
            return response.status, json.load(response)
    except HTTPError as error:
        return error.code, json.loads(error.read() or b"{}")


def resilience() -> None:
    """Stop RabbitMQ, book a car, restart RabbitMQ: the outbox delivers the fact."""
    require_command("docker")
    run(["docker", "compose", "stop", "rabbitmq"])
    rental_id = None
    try:
        status, rental = http_json(
            "POST",
            "http://localhost:8080/rentals",
            {"customerId": "CUST-RESILIENCE", "plateNumber": "XYZ789", "days": 1},
        )
        if status != 201:
            raise RuntimeError(f"Booking must not depend on the broker, got HTTP {status}")
        rental_id = rental["rentalId"]
        print(f"OK rental {rental_id} accepted while RabbitMQ is stopped")
        time.sleep(3)
        _, outbox = http_json("GET", "http://localhost:8080/admin/outbox")
        print(f"OK outbox while the broker is down: {outbox['rows']}")
        if outbox["rows"]["PENDING"] + outbox["rows"]["PUBLISHING"] < 1:
            raise RuntimeError("The fact should wait in the outbox")
        wait_for("http://localhost:8000/health")
        wait_for("http://localhost:8081/health")
    finally:
        run(["docker", "compose", "start", "rabbitmq"])
    deadline = time.monotonic() + 120
    while time.monotonic() < deadline:
        status, _ = http_json("GET", f"http://localhost:8081/insurance/offers/{rental_id}")
        if status == 200:
            print(f"OK offer created for {rental_id} after the broker came back")
            http_json("POST", f"http://localhost:8080/rentals/{rental_id}/return")
            return
        time.sleep(2)
    raise RuntimeError("The outbox did not deliver the pending fact")


def degraded() -> None:
    try:
        urlopen("http://localhost:8080/cars/ABC123/quote?days=3", timeout=8)
    except HTTPError as error:
        if error.code == 503:
            print("OK pricing failure mapped to HTTP 503")
            return
        raise RuntimeError(f"Expected HTTP 503, received HTTP {error.code}") from error
    except URLError as error:
        raise RuntimeError(f"Car rental service unavailable: {error}") from error
    raise RuntimeError("Expected HTTP 503 while pricing-service is stopped")


def compose_test() -> None:
    require_command("docker")
    try:
        compose_up()
        integration()
        resilience()
        run(["docker", "compose", "stop", "pricing-service"])
        degraded()
    finally:
        compose_down()


def require_command(command: str) -> None:
    if shutil.which(command) is None:
        raise RuntimeError(f"Required command not found: {command}")


def prerequisites() -> None:
    checks = {
        "Python": sys.executable,
        "Java": shutil.which("java"),
        "Docker": shutil.which("docker"),
    }
    missing = False

    for name, location in checks.items():
        if location:
            print(f"OK {name}: {location}")
        else:
            print(f"MISSING {name}")
            missing = True

    if missing:
        raise RuntimeError("One or more prerequisites are missing")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "command",
        choices=[
            "prerequisites",
            "test",
            "test-java",
            "test-python",
            "lint",
            "lint-java",
            "lint-python",
            "supply-chain-policy",
            "verify",
            "compose-up",
            "compose-down",
            "compose-test",
            "degraded",
            "integration",
            "resilience",
            "smoke",
        ],
    )
    args = parser.parse_args()

    commands = {
        "prerequisites": prerequisites,
        "test": test,
        "test-java": test_java,
        "test-python": test_python,
        "lint": lint,
        "lint-java": lint_java,
        "lint-python": lint_python,
        "supply-chain-policy": supply_chain_policy,
        "verify": verify,
        "compose-up": compose_up,
        "compose-down": compose_down,
        "compose-test": compose_test,
        "degraded": degraded,
        "integration": integration,
        "resilience": resilience,
        "smoke": smoke,
    }

    try:
        commands[args.command]()
    except (OSError, RuntimeError, subprocess.CalledProcessError) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
