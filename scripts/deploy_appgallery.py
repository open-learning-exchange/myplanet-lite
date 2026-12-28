import hashlib
import json
import os
import sys
import time
from pathlib import Path

import requests

BASE_URL = "https://connect-api.cloud.huawei.com/api"

CLIENT_ID = os.environ["HUAWEI_CLIENT_ID"]
CLIENT_SECRET = os.environ["HUAWEI_CLIENT_SECRET"]
APP_ID = os.environ["HUAWEI_APP_ID"]
CHINA_FLAG = os.environ["HUAWEI_CHINA_FLAG"]

PACKAGE = Path(sys.argv[1])

if not PACKAGE.is_file():
    sys.exit("ERROR: Package not found")

if PACKAGE.suffix not in (".apk", ".aab"):
    sys.exit("ERROR: Invalid package format")

if CHINA_FLAG not in ("0", "1"):
    sys.exit("ERROR: Invalid HUAWEI_CHINA_FLAG")


def get_token():
    response = requests.post(
        f"{BASE_URL}/oauth2/v1/token",
        json={
            "grant_type": "client_credentials",
            "client_id": CLIENT_ID,
            "client_secret": CLIENT_SECRET,
        },
        timeout=60,
    )

    response.raise_for_status()

    token = response.json().get("access_token")

    if not token:
        sys.exit("ERROR: Could not obtain Huawei access token")

    return token


def get_result(data):
    result = data.get("ret", {})

    if isinstance(result, str):
        result = json.loads(result)

    return str(result.get("code", "unknown"))


def check_response(response):
    response.raise_for_status()
    data = response.json()

    if get_result(data) != "0":
        sys.exit(f"Huawei API error: {data.get('ret')}")

    return data


def get_sha256():
    digest = hashlib.sha256()

    with PACKAGE.open("rb") as file:
        for block in iter(lambda: file.read(1024 * 1024), b""):
            digest.update(block)

    return digest.hexdigest()


print("Authenticating with Huawei...")

token = get_token()

headers = {
    "Authorization": f"Bearer {token}",
    "client_id": CLIENT_ID,
    "Content-Type": "application/json",
}

params = {
    "appId": APP_ID,
    "releaseType": 1,
}

print("Requesting upload URL...")

response = requests.get(
    f"{BASE_URL}/publish/v2/upload-url/for-obs",
    headers=headers,
    params={
        **params,
        "fileName": PACKAGE.name,
        "contentLength": PACKAGE.stat().st_size,
        "sha256": get_sha256(),
        "chineseMainlandFlag": CHINA_FLAG,
        "userAgent": "GitHubActions",
    },
    timeout=60,
)

upload_info = check_response(response)["urlInfo"]

print(f"Uploading {PACKAGE.name}...")

with PACKAGE.open("rb") as file:
    response = requests.put(
        upload_info["url"],
        headers=upload_info["headers"],
        data=file,
        timeout=(30, 900),
        allow_redirects=False,
    )

if response.status_code != 200:
    sys.exit(f"Upload failed: HTTP {response.status_code}")

print("Package uploaded successfully")

print("Registering package in AppGallery Connect...")

response = requests.put(
    f"{BASE_URL}/publish/v2/app-file-info",
    headers=headers,
    params=params,
    json={
        "fileType": 5,
        "files": [
            {
                "fileName": PACKAGE.name,
                "fileDestUrl": upload_info["objectId"],
            }
        ],
    },
    timeout=120,
)

package_info = check_response(response)

print("Waiting for Huawei package processing...")

time.sleep(120)

# AAB compilation status
if PACKAGE.suffix == ".aab":
    package_ids = package_info.get("pkgVersion", [])

    if not package_ids:
        sys.exit("ERROR: Huawei did not return AAB package ID")

    for attempt in range(20):
        response = requests.get(
            f"{BASE_URL}/publish/v2/package/compile/status",
            headers=headers,
            params={
                "appId": APP_ID,
                "pkgIds": ",".join(map(str, package_ids)),
            },
            timeout=60,
        )

        states = check_response(response).get("pkgStateList", [])

        if any(state.get("successStatus") == 2 for state in states):
            sys.exit("ERROR: Huawei AAB compilation failed")

        if states and all(
            state.get("successStatus") == 0
            for state in states
        ):
            break

        time.sleep(30)

    else:
        sys.exit("ERROR: Huawei AAB processing timeout")

print("Submitting application for production release...")

for attempt in range(10):
    response = requests.post(
        f"{BASE_URL}/publish/v2/app-submit",
        headers=headers,
        params=params,
        timeout=120,
    )

    response.raise_for_status()
    result = response.json()

    code = get_result(result)

    if code == "0":
        print("SUCCESS: Application submitted for production review")
        break

    if code == "204144660":
        print("Huawei is still processing the package...")
        time.sleep(60)
        continue

    sys.exit(f"Production submission failed: {result.get('ret')}")

else:
    sys.exit("ERROR: Production submission timeout")

print("The application will be released after Huawei approval.")
