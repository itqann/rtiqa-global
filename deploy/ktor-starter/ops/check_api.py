#!/usr/bin/env python3
"""Read-only probe for the public Android origin. No token, redirects or user records."""
import argparse
import http.client
import json
import os
from pathlib import Path
import ssl

HOST = "rtiqa-ktor-api-34871623051.asia-south1.run.app"
ORIGIN = "https://" + HOST


def probe(path, expected):
    connection = http.client.HTTPSConnection(HOST, context=ssl.create_default_context(), timeout=35)
    try:
        connection.request("GET", path, headers={"User-Agent": "Rtiqa-Android-Readiness/1"})
        response = connection.getresponse()
        if response.status != expected:
            raise SystemExit(f"STOP {path} HTTP {response.status}, expected {expected}")
        data = response.read(8193)
        if len(data) > 8192:
            raise SystemExit(f"STOP {path} oversized response")
        print(f"{path} HTTP {expected}", flush=True)
        return data
    finally:
        connection.close()


def official_release():
    # The direct distribution workflow probes the service both before signing
    # and immediately before publication. Both probes must require the complete V19 launch contract.
    return os.environ.get("GITHUB_WORKFLOW_REF") == (
        "itqann/rtiqa-global/.github/workflows/release.yml@refs/heads/main"
    )


def check(expect_math=False, expect_v18=False, expect_v19=False):
    expect_v19 = expect_v19 or official_release()
    if probe("/live", 200).strip() != b"OK":
        raise SystemExit("STOP unexpected liveness response")
    health = json.loads(probe("/health", 200))
    if (health.get("service") != "RTIQA Microservice Gateway Engine" or
            health.get("status") != "UP" or health.get("database") != "UP"):
        raise SystemExit("STOP unexpected service or unhealthy database")
    print("Android Ktor UP, PostgreSQL UP", flush=True)
    status = json.loads(probe("/api/v1/status", 200))
    if status.get("environment") != "production":
        raise SystemExit("STOP unexpected runtime environment")
    probe("/api/v1/courses", 401)
    if expect_v19:
        if (status.get("schema_version") != "19" or
                status.get("game_sync") != "MATH_SPEED,MEMORY_MATRIX" or
                status.get("global_curriculum") != "ENABLED" or
                status.get("logic_cup") != "ENABLED"):
            raise SystemExit("STOP V19 first-release server contract is not active")
        probe("/api/v1/games/records", 401)
        probe("/api/v1/courses/curricula", 401)
        cup = json.loads(probe("/api/v1/logic-cup", 200))
        if (not isinstance(cup, dict) or cup.get("status") not in
                {"UNAVAILABLE", "UPCOMING", "ACTIVE", "FINISHING", "COMPLETED"} or
                "questions" in cup):
            raise SystemExit("STOP unexpected anonymous Logic Cup response")
        print("V19 games, curriculum, Logic Cup and anonymous boundaries verified", flush=True)
    elif expect_v18:
        if (status.get("schema_version") != "18" or
                status.get("game_sync") != "MATH_SPEED,MEMORY_MATRIX" or
                status.get("global_curriculum") != "ENABLED"):
            raise SystemExit("STOP V18 global curriculum and games contract is not active")
        probe("/api/v1/games/records", 401)
        probe("/api/v1/courses/curricula", 401)
        print("V18 global curriculum, games contract, and anonymous denial verified", flush=True)
    elif expect_math:
        if status.get("schema_version") != "17" or status.get("game_sync") != "MATH_SPEED,MEMORY_MATRIX":
            raise SystemExit("STOP combined games server contract is not active")
        probe("/api/v1/games/records", 401)
        print("V17 math and memory service contract and anonymous denial verified", flush=True)


if __name__ == "__main__":
    if Path(__file__).resolve().parents[3].joinpath("core-network/api-origin.txt").read_text().strip() != ORIGIN:
        raise SystemExit("STOP unapproved mobile endpoint")
    parser = argparse.ArgumentParser()
    parser.add_argument("--expect-games", "--expect-math", dest="expect_math", action="store_true",
                        help="Verify the combined V17 math and memory contract before rollout")
    parser.add_argument("--expect-v18", action="store_true",
                        help="Verify the V18 global curriculum and combined games contract after approved rollout")
    parser.add_argument("--expect-v19", action="store_true",
                        help="Verify the complete first-release contract on V19")
    args = parser.parse_args()
    check(args.expect_math, expect_v18=args.expect_v18, expect_v19=args.expect_v19)
