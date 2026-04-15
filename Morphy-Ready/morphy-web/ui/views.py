# region Imports
import json
import io
import logging
import os
import re
import secrets
import uuid
import zipfile
from datetime import datetime, timezone
from pathlib import PurePosixPath

from django.conf import settings
from django.contrib.auth.hashers import check_password, make_password
from django.http import HttpResponse, JsonResponse
from django.shortcuts import render
from django.views.decorators.http import require_http_methods
from google.cloud import pubsub_v1
from google.cloud import storage
from google.auth.credentials import AnonymousCredentials
from .job_contracts import DiscoveryMode, Execution, JobTicket, Upload, UploadKind, JobAction
# endregion

# region Module Logger
logger = logging.getLogger(__name__)
# endregion


USER_ACCOUNTS_BLOB = "system/user_accounts.json"
EMAIL_PATTERN = re.compile(r"^[^@\s]+@[^@\s]+\.[^@\s]+$")
MIN_PASSWORD_LENGTH = 8
SHARES_META_KEY = "__shares__"
PROJECT_PERMISSION_OWNER = "owner"
PROJECT_PERMISSION_VIEWER = "viewer"
SUPPORTED_JAVA_VERSIONS = [17, 21, 24]
APP_ENGINE_PROXY_MAX_DOWNLOAD_BYTES = 30 * 1024 * 1024
DEFAULT_EXECUTE_TICKET_POOL_LIMIT = 5000
DEFAULT_STATUS_JSON_READ_LIMIT_BYTES = 2 * 1024 * 1024


def _read_env_positive_int(name: str, default: int) -> int:
    raw = (os.getenv(name, "") or "").strip()
    if not raw:
        return default
    try:
        parsed = int(raw)
    except ValueError:
        return default
    return parsed if parsed > 0 else default


EXECUTE_TICKET_POOL_LIMIT = _read_env_positive_int(
    "MORPHY_WEB_EXECUTE_TICKET_POOL_LIMIT", DEFAULT_EXECUTE_TICKET_POOL_LIMIT
)
STATUS_JSON_READ_LIMIT_BYTES = _read_env_positive_int(
    "MORPHY_WEB_STATUS_JSON_READ_LIMIT_BYTES", DEFAULT_STATUS_JSON_READ_LIMIT_BYTES
)


def _normalize_strategy(value: str) -> str:
    if not value:
        return "1stOrderComplete"
    normalized = str(value).strip()
    if not normalized:
        return "1stOrderComplete"
    normalized = normalized.replace("_", "").replace("-", "").replace(" ", "")
    if normalized.lower() in {"firstorder", "firstordercomplete", "firstordercomplete"}:
        return "1stOrderComplete"
    if normalized.lower() in {"combination", "combinationcomplete"}:
        return "combinationComplete"
    if normalized.lower() in {"permutation", "permutationcomplete"}:
        return "permutationComplete"
    if normalized.lower() in {"directedwalk"}:
        return "directedWalk"
    if normalized.lower() in {"randomwalk"}:
        return "randomWalk"
    if normalized.lower() in {"randomtarget"}:
        return "randomTarget"
    if normalized.lower() in {"gaoptimizefilter"}:
        return "gaOptimizeFilter"
    if normalized.lower() in {"gaoptimizeweakestremoval"}:
        return "gaOptimizeWeakestRemoval"
    if normalized.lower() in {"gaoptimizerandomremoval", "gaoptimizeraandomremoval"}:
        return "gaOptimizeRandomRemoval"
    if normalized.lower() in {"gaoptimizestrongestmutate"}:
        return "gaOptimizeStrongestMutation"
    return normalized


def _read_positive_int(value, key: str, default: int, minimum: int = 1) -> int:
    if value is None:
        return default
    try:
        parsed = int(value)
    except (TypeError, ValueError):
        raise ValueError(f"{key} must be an integer.")
    if parsed < minimum:
        raise ValueError(f"{key} must be >= {minimum}.")
    return parsed


def _read_non_negative_float(value, key: str, default: float, minimum: float = 0.0) -> float:
    if value is None:
        return default
    try:
        parsed = float(value)
    except (TypeError, ValueError):
        raise ValueError(f"{key} must be a number.")
    if parsed < minimum:
        raise ValueError(f"{key} must be >= {minimum}.")
    return parsed


def _read_list_of_strings(value, key: str):
    if value is None:
        return []
    if isinstance(value, list):
        return [str(item) for item in value]
    if isinstance(value, str):
        raw = [segment.strip() for segment in value.split(",") if segment.strip()]
        return raw
    raise ValueError(f"{key} must be a list.")


def _has_upload_kind(ticket_payload: dict, upload_kind: UploadKind) -> bool:
    uploads = ticket_payload.get("ticket", {}).get("uploads", [])
    for upload in uploads:
        if upload.get("kind") == upload_kind.value:
            return True
    return False


def _normalize_email(value: str) -> str:
    return (value or "").strip().lower()


def _validate_email(value: str) -> str:
    email = _normalize_email(value)
    if not email or not EMAIL_PATTERN.match(email):
        raise ValueError("A valid email address is required.")
    return email


def _validate_password(value: str) -> str:
    password = str(value or "")
    if len(password) < MIN_PASSWORD_LENGTH:
        raise ValueError(f"Password must be at least {MIN_PASSWORD_LENGTH} characters.")
    return password


def _read_accounts(bucket):
    payload = _read_json_blob(bucket, USER_ACCOUNTS_BLOB)
    if payload is None:
        return {}
    if not isinstance(payload, dict):
        raise ValueError("Invalid user_accounts.json format.")
    return payload


def _write_accounts(bucket, accounts: dict):
    if not isinstance(accounts, dict):
        raise ValueError("Accounts payload must be a JSON object.")
    _write_json_blob(bucket, USER_ACCOUNTS_BLOB, accounts)


def _get_account(accounts: dict, email: str):
    account = accounts.get(email) if isinstance(accounts, dict) else None
    if not isinstance(account, dict):
        return None
    projects = account.get("projects")
    if not isinstance(projects, dict):
        account["projects"] = {}
    return account


def _get_shares_map(accounts: dict):
    shares = accounts.get(SHARES_META_KEY)
    if not isinstance(shares, dict):
        shares = {}
        accounts[SHARES_META_KEY] = shares
    return shares


def _project_entry(raw_value, project_id: str, default_owner: str, default_permission: str):
    if isinstance(raw_value, dict):
        entry = dict(raw_value)
        name = str(entry.get("name") or "").strip() or f"Project {project_id[:8]}"
        owner = _normalize_email(entry.get("owner") or default_owner)
        permission = str(entry.get("permission") or default_permission).strip().lower()
        if permission not in {PROJECT_PERMISSION_OWNER, PROJECT_PERMISSION_VIEWER}:
            permission = default_permission
        share = entry.get("share")
        if not isinstance(share, dict):
            share = {"enabled": False, "token": ""}
        enabled = bool(share.get("enabled"))
        token = str(share.get("token") or "")
        return {
            "name": name,
            "owner": owner,
            "permission": permission,
            "share": {"enabled": enabled, "token": token},
        }
    return {
        "name": str(raw_value or "").strip() or f"Project {project_id[:8]}",
        "owner": _normalize_email(default_owner),
        "permission": default_permission,
        "share": {"enabled": False, "token": ""},
    }


def _get_project_map(account: dict, default_owner: str, default_permission: str):
    projects = account.setdefault("projects", {})
    normalized = {}
    changed = False
    for project_id, raw_value in projects.items():
        entry = _project_entry(raw_value, project_id, default_owner, default_permission)
        normalized[project_id] = entry
        if raw_value != entry:
            changed = True
    if changed:
        account["projects"] = normalized
    return account["projects"]


def _get_project_access(bucket, email: str, project_id: str):
    accounts = _read_accounts(bucket)
    account = _get_account(accounts, email)
    if not account:
        return None
    projects = _get_project_map(account, email, PROJECT_PERMISSION_OWNER)
    entry = projects.get(project_id)
    if not isinstance(entry, dict):
        return None
    # Persist any lazy migration to object form.
    _write_accounts(bucket, accounts)
    return entry


def _require_authenticated_email(request) -> str:
    email = _normalize_email(request.session.get("user_email", ""))
    if not email:
        raise PermissionError("Login required.")
    return email


def _user_owns_project(bucket, email: str, project_id: str) -> bool:
    access = _get_project_access(bucket, email, project_id)
    if not access:
        return False
    return access.get("permission") == PROJECT_PERMISSION_OWNER


def _user_has_project_access(bucket, email: str, project_id: str) -> bool:
    return _get_project_access(bucket, email, project_id) is not None


def _register_user_account(bucket, email: str, password: str, name: str = ""):
    normalized_email = _validate_email(email)
    raw_password = _validate_password(password)
    accounts = _read_accounts(bucket)
    account = _get_account(accounts, normalized_email)
    if account is not None and account.get("passwordHash"):
        raise ValueError("Account already exists. Please login.")

    if account is None:
        account = {"name": (name or "").strip(), "projects": {}}
        accounts[normalized_email] = account
    elif name and str(name).strip():
        account["name"] = str(name).strip()

    account["passwordHash"] = make_password(raw_password)
    _write_accounts(bucket, accounts)
    return account


def _login_user_account(bucket, email: str, password: str):
    normalized_email = _validate_email(email)
    raw_password = _validate_password(password)
    accounts = _read_accounts(bucket)
    account = _get_account(accounts, normalized_email)
    if account is None:
        raise ValueError("Account not found. Please register first.")

    stored_hash = account.get("passwordHash", "")
    if not stored_hash:
        # Upgrade legacy email-only account to password-based auth.
        account["passwordHash"] = make_password(raw_password)
        _write_accounts(bucket, accounts)
        return account

    if not check_password(raw_password, stored_hash):
        raise ValueError("Invalid email or password.")
    return account


def _attach_project_to_user(bucket, email: str, project_id: str, project_name: str):
    normalized_email = _validate_email(email)
    accounts = _read_accounts(bucket)
    account = _get_account(accounts, normalized_email)
    if account is None:
        raise ValueError("User account does not exist.")
    projects = _get_project_map(account, normalized_email, PROJECT_PERMISSION_OWNER)
    projects[project_id] = {
        "name": (project_name or "").strip() or f"Project {project_id[:8]}",
        "owner": normalized_email,
        "permission": PROJECT_PERMISSION_OWNER,
        "share": {"enabled": False, "token": ""},
    }
    _write_accounts(bucket, accounts)
    return account


def _rename_project_for_user(bucket, email: str, project_id: str, project_name: str):
    normalized_email = _validate_email(email)
    new_name = (project_name or "").strip()
    if not new_name:
        raise ValueError("projectName is required.")
    accounts = _read_accounts(bucket)
    account = _get_account(accounts, normalized_email)
    if account is None:
        raise ValueError("User account does not exist.")
    projects = _get_project_map(account, normalized_email, PROJECT_PERMISSION_OWNER)
    entry = projects.get(project_id)
    if not isinstance(entry, dict):
        raise ValueError("Project not found for current user.")
    if entry.get("permission") != PROJECT_PERMISSION_OWNER:
        raise PermissionError("Only owner can rename this project.")
    entry["name"] = new_name
    _write_accounts(bucket, accounts)
    return account


def _delete_project_for_user(bucket, email: str, project_id: str):
    normalized_email = _validate_email(email)
    accounts = _read_accounts(bucket)
    account = _get_account(accounts, normalized_email)
    if account is None:
        raise ValueError("User account does not exist.")
    projects = _get_project_map(account, normalized_email, PROJECT_PERMISSION_OWNER)
    entry = projects.get(project_id)
    if not isinstance(entry, dict):
        raise ValueError("Project not found for current user.")
    if entry.get("permission") != PROJECT_PERMISSION_OWNER:
        raise PermissionError("Only owner can delete this project.")
    del projects[project_id]
    token = str((entry.get("share") or {}).get("token") or "").strip()
    if token:
        shares = _get_shares_map(accounts)
        shares.pop(token, None)
    _write_accounts(bucket, accounts)
    return account


def _delete_project_blobs(bucket, project_id: str):
    prefix = f"{project_id}/"
    for blob in bucket.list_blobs(prefix=prefix):
        blob.delete()


# region Legacy Morphy HTTP API Helpers
# Legacy Spring session/command endpoints are intentionally not used by current UI flow.
# endregion


# region Session-Scoped GCS Helper Functions
def _require_session_id(request, require_write: bool = False):
    _require_authenticated_email(request)
    session_id = request.session.get("session_id")
    if not session_id:
        raise ValueError("No session. Create a session first.")
    email = _require_authenticated_email(request)
    bucket = _storage_bucket()
    access = _get_project_access(bucket, email, session_id)
    if access is None:
        raise PermissionError("Session is not linked to current user account.")
    if require_write and access.get("permission") != PROJECT_PERMISSION_OWNER:
        raise PermissionError("Viewer mode is read-only for shared projects.")
    return session_id


def _require_bucket_name():
    bucket_name = settings.GCS_BUCKET.strip()
    if not bucket_name:
        raise ValueError("GCS_BUCKET is not configured.")
    return bucket_name


def _sanitize_relative_path(path_value: str) -> str:
    path_value = (path_value or "").strip().replace("\\", "/").lstrip("/")
    if not path_value:
        raise ValueError("Path is required.")
    normalized = str(PurePosixPath(path_value))
    if normalized in (".", ""):
        raise ValueError("Path is required.")
    if normalized.startswith("../") or normalized == ".." or "/../" in f"/{normalized}/":
        raise ValueError("Invalid path.")
    return normalized


def _scoped_blob_name(session_id: str, relative_path: str) -> str:
    safe_path = _sanitize_relative_path(relative_path)
    scoped = f"{session_id}/{safe_path}"
    if not scoped.startswith(f"{session_id}/"):
        raise ValueError("Invalid scoped path.")
    return scoped


def _uploads_relative_path(path_value: str) -> str:
    safe_path = _sanitize_relative_path(path_value)
    if not (safe_path == "uploads" or safe_path.startswith("uploads/") or safe_path == "outputs" or safe_path.startswith("outputs/")):
        raise ValueError("Path must be under uploads/ or outputs/.")
    return safe_path


def _storage_bucket():
    client = storage.Client(project=settings.GCS_PROJECT_ID or None)
    return client.bucket(_require_bucket_name())


def _ticket_blob_name(session_id: str) -> str:
    return f"{session_id}/jobs/current-ticket.json"


def _status_blob_name(session_id: str) -> str:
    return f"{session_id}/jobs/status.json"


def _cancel_blob_name(session_id: str) -> str:
    return f"{session_id}/outputs/cancel.requested"


def _session_subfolders(session_id: str):
    return [
        f"{session_id}/uploads/spec/.keep",
        f"{session_id}/uploads/lib/.keep",
        f"{session_id}/uploads/data/.keep",
        f"{session_id}/outputs/.keep",
        f"{session_id}/jobs/.keep",
    ]

def _clear_session_outputs(bucket, session_id: str):
    prefix = f"{session_id}/outputs/"
    blobs = list(bucket.list_blobs(prefix=prefix))
    for blob in blobs:
        blob.delete()
    bucket.blob(f"{session_id}/outputs/.keep").upload_from_string("", content_type="text/plain")


def _now_iso():
    return datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")


def _default_ticket_payload(session_id: str):
    ticket = JobTicket(
        job_id=session_id,
        version="1.0",
        preset="default-morph",
        params={},
        uploads=[],
        execution=Execution(
            discovery_mode=DiscoveryMode.AUTO,
            workspace_prefix=f"gs://{_require_bucket_name()}/{session_id}/",
            output_prefix=f"gs://{_require_bucket_name()}/{session_id}/outputs/",
        ),
    )
    return {
        "sessionId": session_id,
        "state": "DRAFT",
        "submitted": False,
        "uploadsLocked": False,
        "createdAt": _now_iso(),
        "submittedAt": None,
        "ticket": ticket.to_dict(),
    }


def _read_json_blob(bucket, blob_name: str):
    blob = bucket.blob(blob_name)
    if not blob.exists():
        return None
    content = blob.download_as_text()
    if not content.strip():
        return None
    return json.loads(content)


def _write_json_blob(bucket, blob_name: str, payload: dict):
    blob = bucket.blob(blob_name)
    blob.upload_from_string(
        json.dumps(payload, ensure_ascii=True, indent=2),
        content_type="application/json",
    )


def _load_ticket_or_error(session_id: str):
    bucket = _storage_bucket()
    payload = _read_json_blob(bucket, _ticket_blob_name(session_id))
    if payload is None:
        raise ValueError("Ticket draft not found for this session.")
    return bucket, payload


def _worker_state_if_any(bucket, session_id: str):
    status = _status_payload_if_any(bucket, session_id)
    if not status:
        return None
    return status.get("state")


def _extract_state_from_status_prefix(blob):
    if blob is None:
        return None
    try:
        prefix_bytes = blob.download_as_bytes(start=0, end=65535)
    except Exception:
        return None
    try:
        prefix = prefix_bytes.decode("utf-8", errors="ignore")
    except Exception:
        return None
    match = re.search(r'"state"\s*:\s*"([A-Z_]+)"', prefix)
    if not match:
        return None
    return match.group(1)


def _minimal_status_payload(state: str, size_bytes: int, limit_bytes: int):
    normalized = (state or "RUNNING").strip().upper() or "RUNNING"
    return {
        "version": "1.0",
        "state": normalized,
        "phase": normalized,
        "statusVersion": 1,
        "iterations": [],
        "progress": {
            "completedIterations": 0,
            "totalIterations": 0,
            "percent": 0,
            "statusBlobTooLarge": True,
            "statusBlobSizeBytes": size_bytes,
            "statusBlobReadLimitBytes": limit_bytes,
        },
        "errorSummary": (
            "Status payload is too large for web polling read. "
            "Use replay/download artifacts for full details."
        ),
    }


def _status_payload_if_any(bucket, session_id: str):
    blob_name = _status_blob_name(session_id)
    blob = bucket.blob(blob_name)
    if not blob.exists():
        return None
    blob.reload()
    size_bytes = int(blob.size or 0)
    if size_bytes > STATUS_JSON_READ_LIMIT_BYTES:
        state = _extract_state_from_status_prefix(blob) or "RUNNING"
        logger.warning(
            "event=workflow.status.read_limited sessionId=%s blob=%s sizeBytes=%s limitBytes=%s state=%s",
            session_id,
            blob_name,
            size_bytes,
            STATUS_JSON_READ_LIMIT_BYTES,
            state,
        )
        return _minimal_status_payload(state, size_bytes, STATUS_JSON_READ_LIMIT_BYTES)
    return _read_json_blob(bucket, blob_name)


def _compact_job_status_for_state(status_payload: dict):
    if not isinstance(status_payload, dict):
        return status_payload
    compact = dict(status_payload)
    iterations = compact.get("iterations")
    if not isinstance(iterations, list):
        return compact

    max_iterations = _read_env_positive_int("MORPHY_WEB_STATE_MAX_ITERATIONS", 30)
    max_produced_ids = _read_env_positive_int("MORPHY_WEB_STATE_MAX_PRODUCED_IDS", 20)
    max_failures = _read_env_positive_int("MORPHY_WEB_STATE_MAX_FAILURES", 20)
    truncated_count = max(0, len(iterations) - max_iterations)

    selected = iterations[-max_iterations:] if max_iterations > 0 else []
    compact_iterations = []
    for item in selected:
        if not isinstance(item, dict):
            continue
        it = dict(item)
        details = dict(it.get("details") or {})

        produced = it.get("producedIds")
        if isinstance(produced, list) and len(produced) > max_produced_ids:
            it["producedIds"] = produced[:max_produced_ids]
            details["producedIdsTruncated"] = True
            details["producedIdsTotal"] = len(produced)

        failures = it.get("failures")
        if isinstance(failures, list) and len(failures) > max_failures:
            it["failures"] = failures[:max_failures]
            details["failuresTruncated"] = True
            details["failuresTotal"] = len(failures)

        it["details"] = details
        compact_iterations.append(it)

    compact["iterations"] = compact_iterations
    if truncated_count > 0:
        progress = dict(compact.get("progress") or {})
        progress["truncatedIterations"] = truncated_count
        compact["progress"] = progress
    return compact


def _load_replay_iterations(bucket, session_id: str, status_payload: dict):
    prefix = f"{session_id}/outputs/events/"
    max_events = _read_env_positive_int("MORPHY_WEB_REPLAY_MAX_EVENTS", 2000)
    events = []
    try:
        for blob in bucket.list_blobs(prefix=prefix):
            name = blob.name or ""
            if not name.endswith(".json"):
                continue
            events.append(blob)
    except Exception:
        events = []

    if events:
        events.sort(key=lambda b: b.name)
        if max_events > 0 and len(events) > max_events:
            events = events[-max_events:]
        timeline = []
        for blob in events:
            try:
                item = json.loads(blob.download_as_text())
            except Exception:
                continue
            details = item.get("details") or {}
            timeline.append(
                {
                    "index": item.get("index"),
                    "phase": item.get("phase") or details.get("phase"),
                    "status": item.get("status"),
                    "startedAt": item.get("startedAt"),
                    "endedAt": item.get("endedAt"),
                    "summary": item.get("summary"),
                    "beforeCount": details.get("beforeCount"),
                    "afterCount": details.get("afterCount"),
                    "producedIds": item.get("producedIds") or [],
                    "failures": item.get("failures") or [],
                    "nextActions": item.get("nextActions") or [],
                    "details": details,
                }
            )
        if timeline:
            return timeline

    # Fallback to compact status iterations when no per-iteration event artifacts are available.
    status_payload = status_payload or {}
    iterations = status_payload.get("iterations") or []
    timeline = []
    for item in iterations:
        details = item.get("details") or {}
        timeline.append(
            {
                "index": item.get("index"),
                "phase": details.get("phase"),
                "status": item.get("status"),
                "startedAt": item.get("startedAt"),
                "endedAt": item.get("endedAt"),
                "summary": item.get("summary"),
                "beforeCount": details.get("beforeCount"),
                "afterCount": details.get("afterCount"),
                "producedIds": item.get("producedIds") or [],
                "failures": item.get("failures") or [],
                "nextActions": item.get("nextActions") or [],
                "details": details,
            }
        )
    return timeline


def _clear_cancel_marker(bucket, session_id: str):
    marker = bucket.blob(_cancel_blob_name(session_id))
    if marker.exists():
        marker.delete()


def _clear_job_lock(bucket, job_id: str):
    lock_blob_name = f"{job_id}/jobs/lock.json"
    lock_blob = bucket.blob(lock_blob_name)
    if lock_blob.exists():
        lock_blob.delete()


def _uploads_locked(bucket, ticket_payload: dict):
    if not ticket_payload.get("submitted"):
        return False
    session_id = ticket_payload.get("sessionId")
    worker_state = _worker_state_if_any(bucket, session_id)
    if worker_state in ("DONE", "COMPLETED", "PAUSED", "FAILED"):
        return False
    return True


def _infer_upload_kind(file_name: str):
    lower = (file_name or "").lower()
    if lower.endswith(".class"):
        return UploadKind.SPEC_CLASS
    if lower.endswith(".jar"):
        return UploadKind.SPEC_JAR
    if lower.endswith(".csv"):
        return UploadKind.DATA_CSV
    return UploadKind.DATA_FILE


def _folder_for_kind(kind: UploadKind):
    if kind in (UploadKind.SPEC_CLASS, UploadKind.SPEC_JAR):
        return "uploads/spec" if kind == UploadKind.SPEC_CLASS else "uploads/lib"
    return "uploads/data"


def _class_major_from_bytes(class_bytes: bytes) -> int:
    if len(class_bytes) < 8 or class_bytes[:4] != b"\xCA\xFE\xBA\xBE":
        raise ValueError("Invalid .class file format.")
    return int.from_bytes(class_bytes[6:8], byteorder="big", signed=False)


def _class_major_from_jar_bytes(jar_bytes: bytes) -> int:
    majors = []
    try:
        with zipfile.ZipFile(io.BytesIO(jar_bytes), "r") as archive:
            for info in archive.infolist():
                if info.is_dir() or not info.filename.lower().endswith(".class"):
                    continue
                with archive.open(info, "r") as fp:
                    header = fp.read(8)
                    majors.append(_class_major_from_bytes(header))
    except zipfile.BadZipFile as exc:
        raise ValueError("Invalid JAR file format.") from exc
    if not majors:
        raise ValueError("JAR does not contain any .class files.")
    return max(majors)


def _required_runtime_for_class_major(major: int):
    # Class file major mapping: Java N -> major (N + 44).
    if major <= 61:
        return {"javaVersion": 17, "requiredShard": "java17"}
    if major <= 65:
        return {"javaVersion": 21, "requiredShard": "java21"}
    if major <= 68:
        return {"javaVersion": 24, "requiredShard": "java24"}
    raise ValueError(
        f"Unsupported class major version {major}. "
        "Supported worker runtimes are Java 17/21/24."
    )


def _detect_runtime_from_artifact(file_name: str, content: bytes, kind: UploadKind):
    major = None
    if kind == UploadKind.SPEC_CLASS:
        major = _class_major_from_bytes(content)
    elif kind == UploadKind.SPEC_JAR:
        major = _class_major_from_jar_bytes(content)
    if major is None:
        return None
    runtime = _required_runtime_for_class_major(major)
    runtime["classMajorVersion"] = major
    runtime["fileName"] = file_name
    return runtime


def _blob_name_from_gcs_uri(bucket_name: str, gcs_uri: str) -> str:
    prefix = f"gs://{bucket_name}/"
    if not gcs_uri or not gcs_uri.startswith(prefix):
        raise ValueError(f"Unsupported GCS URI for current bucket: {gcs_uri}")
    return gcs_uri[len(prefix):]


def _detect_runtime_from_ticket_uploads(bucket, ticket_payload: dict):
    uploads = ticket_payload.get("ticket", {}).get("uploads", [])
    if not isinstance(uploads, list):
        return None
    strongest = None
    for upload in uploads:
        kind_value = str(upload.get("kind") or "").strip()
        if kind_value not in {UploadKind.SPEC_CLASS.value, UploadKind.SPEC_JAR.value}:
            continue
        gcs_uri = str(upload.get("gcsUri") or "").strip()
        blob_name = _blob_name_from_gcs_uri(bucket.name, gcs_uri)
        blob = bucket.blob(blob_name)
        if not blob.exists():
            continue
        content = blob.download_as_bytes()
        runtime = _detect_runtime_from_artifact(
            str(upload.get("filename") or PurePosixPath(blob_name).name),
            content,
            UploadKind(kind_value),
        )
        if runtime is None:
            continue
        if strongest is None or runtime["classMajorVersion"] > strongest["classMajorVersion"]:
            strongest = runtime
    return strongest


def _count_temp_mts_cases(bucket, session_id: str):
    blob = bucket.blob(f"{session_id}/outputs/temp.mts")
    if not blob.exists():
        return None
    try:
        payload = blob.download_as_bytes()
        rows = json.loads(payload.decode("utf-8"))
    except Exception:
        logger.warning("event=workflow.execute.chunking.snapshot_parse_failed sessionId=%s", session_id)
        return None
    if not isinstance(rows, list):
        return None
    return len(rows)


def _publish_job_ticket(ticket_payload: dict):
    emulator_host = (settings.PUBSUB_EMULATOR_HOST or "").strip()
    if emulator_host:
        os.environ["PUBSUB_EMULATOR_HOST"] = emulator_host
        publisher = pubsub_v1.PublisherClient(
            client_options={"api_endpoint": emulator_host},
            credentials=AnonymousCredentials(),
        )
    else:
        publisher = pubsub_v1.PublisherClient()
    topic_path = publisher.topic_path(settings.PUBSUB_PROJECT_ID, settings.PUBSUB_TOPIC)
    message = json.dumps(ticket_payload["ticket"], ensure_ascii=True).encode("utf-8")
    params = ticket_payload.get("ticket", {}).get("params", {}) or {}
    required_shard = str(params.get("requiredShard") or "").strip()
    job_type = str(params.get("jobType") or "").strip()
    future = publisher.publish(
        topic_path,
        message,
        session_id=ticket_payload["sessionId"],
        job_id=ticket_payload["ticket"]["jobId"],
        required_shard=required_shard,
        job_type=job_type,
    )
    return future.result(timeout=20)


def _build_queued_status_payload(job_id: str):
    now = _now_iso()
    return {
        "version": "1.0",
        "jobId": job_id,
        "state": "QUEUED",
        "phase": "QUEUED",
        "statusVersion": 1,
        "worker": {},
        "resolvedPlan": {},
        "progress": {
            "completedIterations": 0,
            "totalIterations": 0,
            "percent": 0,
        },
        "iterations": [],
        "logSummary": {
            "lastMessage": "Job queued.",
            "lineCount": 0,
            "tail": [],
        },
        "errorSummary": None,
        "timestamps": {
            "queuedAt": now,
            "startedAt": None,
            "updatedAt": now,
            "finishedAt": None,
        },
    }


def _extract_session_id_from_request(request):
    session_id = (request.POST.get("sessionId") or "").strip()
    if session_id:
        return session_id
    if request.body:
        try:
            payload = json.loads(request.body.decode("utf-8"))
            return (payload.get("sessionId") or "").strip()
        except Exception:
            return ""
    return ""


def _build_account_response(email: str, account: dict):
    owner_email = _normalize_email(email)
    if not isinstance(account, dict):
        account = {"projects": {}}
    projects = _get_project_map(account, owner_email, PROJECT_PERMISSION_OWNER)
    project_list = []
    for project_id, entry in projects.items():
        share = entry.get("share") if isinstance(entry, dict) else {}
        if not isinstance(share, dict):
            share = {"enabled": False, "token": ""}
        permission = entry.get("permission", PROJECT_PERMISSION_OWNER)
        is_owner = permission == PROJECT_PERMISSION_OWNER and _normalize_email(
            entry.get("owner", owner_email)
        ) == owner_email
        share_enabled = bool(share.get("enabled")) if is_owner else False
        share_token = str(share.get("token") or "") if is_owner else ""
        project_list.append(
            {
                "projectId": project_id,
                "projectName": entry.get("name", f"Project {project_id[:8]}"),
                "permission": permission,
                "owner": entry.get("owner", owner_email),
                "shareEnabled": share_enabled,
                "shareToken": share_token,
            }
        )
    return {
        "email": email,
        "name": (account or {}).get("name", ""),
        "projects": project_list,
    }
# endregion


# region Auth Endpoints
@require_http_methods(["GET"])
def auth_me(request):
    try:
        email = _normalize_email(request.session.get("user_email", ""))
        if not email:
            return JsonResponse({"authenticated": False, "user": None})
        bucket = _storage_bucket()
        accounts = _read_accounts(bucket)
        account = _get_account(accounts, email)
        if account is None:
            request.session.pop("user_email", None)
            request.session.pop("user_name", None)
            request.session.pop("session_id", None)
            return JsonResponse({"authenticated": False, "user": None})
        request.session["user_name"] = account.get("name", "")
        return JsonResponse(
            {"authenticated": True, "user": _build_account_response(email, account)}
        )
    except Exception as exc:
        logger.exception("event=auth.me.error")
        return JsonResponse({"error": str(exc)}, status=400)


@require_http_methods(["POST"])
def auth_register(request):
    try:
        payload = {}
        if request.body:
            try:
                payload = json.loads(request.body.decode("utf-8"))
            except Exception:
                payload = {}
        email = _validate_email(payload.get("email") or request.POST.get("email") or "")
        password = _validate_password(payload.get("password") or request.POST.get("password") or "")
        name = (payload.get("name") or request.POST.get("name") or "").strip()

        bucket = _storage_bucket()
        account = _register_user_account(bucket, email, password, name)

        request.session["user_email"] = email
        request.session["user_name"] = account.get("name", "")

        return JsonResponse(
            {"authenticated": True, "user": _build_account_response(email, account)}
        )
    except Exception as exc:
        logger.exception("event=auth.register.error")
        return JsonResponse({"error": str(exc)}, status=400)


@require_http_methods(["POST"])
def auth_login(request):
    try:
        payload = {}
        if request.body:
            try:
                payload = json.loads(request.body.decode("utf-8"))
            except Exception:
                payload = {}
        email = _validate_email(payload.get("email") or request.POST.get("email") or "")
        password = _validate_password(payload.get("password") or request.POST.get("password") or "")

        bucket = _storage_bucket()
        account = _login_user_account(bucket, email, password)

        request.session["user_email"] = email
        request.session["user_name"] = account.get("name", "")

        active_session = request.session.get("session_id")
        if active_session and not _user_owns_project(bucket, email, active_session):
            request.session.pop("session_id", None)

        return JsonResponse(
            {"authenticated": True, "user": _build_account_response(email, account)}
        )
    except Exception as exc:
        logger.exception("event=auth.login.error")
        return JsonResponse({"error": str(exc)}, status=400)


@require_http_methods(["POST"])
def auth_logout(request):
    request.session.pop("user_email", None)
    request.session.pop("user_name", None)
    request.session.pop("session_id", None)
    request.session.pop("spec_class", None)
    request.session.pop("spec_methods", None)
    return JsonResponse({"authenticated": False})


@require_http_methods(["POST"])
def auth_project_rename(request):
    try:
        user_email = _require_authenticated_email(request)
        payload = {}
        if request.body:
            try:
                payload = json.loads(request.body.decode("utf-8"))
            except Exception:
                payload = {}
        project_id = (payload.get("projectId") or request.POST.get("projectId") or "").strip()
        project_name = (payload.get("projectName") or request.POST.get("projectName") or "").strip()
        if not project_id:
            raise ValueError("projectId is required.")
        try:
            uuid.UUID(project_id)
        except ValueError as exc:
            raise ValueError("projectId must be a valid UUID.") from exc

        bucket = _storage_bucket()
        account = _rename_project_for_user(bucket, user_email, project_id, project_name)
        return JsonResponse(
            {"ok": True, "user": _build_account_response(user_email, account)}
        )
    except Exception as exc:
        logger.exception("event=auth.project.rename.error")
        return JsonResponse({"error": str(exc)}, status=400)


@require_http_methods(["POST"])
def auth_project_delete(request):
    try:
        user_email = _require_authenticated_email(request)
        payload = {}
        if request.body:
            try:
                payload = json.loads(request.body.decode("utf-8"))
            except Exception:
                payload = {}
        project_id = (payload.get("projectId") or request.POST.get("projectId") or "").strip()
        if not project_id:
            raise ValueError("projectId is required.")
        try:
            uuid.UUID(project_id)
        except ValueError as exc:
            raise ValueError("projectId must be a valid UUID.") from exc

        bucket = _storage_bucket()
        if not _user_owns_project(bucket, user_email, project_id):
            return JsonResponse({"error": "You do not have access to this project."}, status=403)

        worker_state = _worker_state_if_any(bucket, project_id)
        if worker_state in {"QUEUED", "RUNNING"}:
            return JsonResponse({"error": "Cannot delete a running project."}, status=409)

        account = _delete_project_for_user(bucket, user_email, project_id)
        _delete_project_blobs(bucket, project_id)

        if request.session.get("session_id") == project_id:
            request.session.pop("session_id", None)
            request.session.pop("spec_class", None)
            request.session.pop("spec_methods", None)

        return JsonResponse(
            {"ok": True, "deletedProjectId": project_id, "user": _build_account_response(user_email, account)}
        )
    except Exception as exc:
        logger.exception("event=auth.project.delete.error")
        return JsonResponse({"error": str(exc)}, status=400)


@require_http_methods(["POST"])
def auth_project_share(request):
    try:
        user_email = _require_authenticated_email(request)
        payload = {}
        if request.body:
            try:
                payload = json.loads(request.body.decode("utf-8"))
            except Exception:
                payload = {}
        project_id = (payload.get("projectId") or request.POST.get("projectId") or "").strip()
        if not project_id:
            raise ValueError("projectId is required.")
        try:
            uuid.UUID(project_id)
        except ValueError as exc:
            raise ValueError("projectId must be a valid UUID.") from exc

        bucket = _storage_bucket()
        accounts = _read_accounts(bucket)
        account = _get_account(accounts, user_email)
        if account is None:
            raise ValueError("User account does not exist.")
        projects = _get_project_map(account, user_email, PROJECT_PERMISSION_OWNER)
        entry = projects.get(project_id)
        if not isinstance(entry, dict):
            raise ValueError("Project not found.")
        if entry.get("permission") != PROJECT_PERMISSION_OWNER:
            raise PermissionError("Only owner can share this project.")

        share = entry.get("share")
        if not isinstance(share, dict):
            share = {"enabled": False, "token": ""}
        token = str(share.get("token") or "").strip()
        if not token:
            token = secrets.token_urlsafe(24)
        share["enabled"] = True
        share["token"] = token
        entry["share"] = share

        shares = _get_shares_map(accounts)
        shares[token] = {
            "projectId": project_id,
            "ownerEmail": _normalize_email(user_email),
            "permission": PROJECT_PERMISSION_VIEWER,
            "enabled": True,
            "createdAt": _now_iso(),
        }
        _write_accounts(bucket, accounts)

        share_url = request.build_absolute_uri(f"/?shareToken={token}")
        return JsonResponse(
            {
                "ok": True,
                "projectId": project_id,
                "permission": PROJECT_PERMISSION_VIEWER,
                "shareToken": token,
                "shareUrl": share_url,
                "user": _build_account_response(user_email, account),
            }
        )
    except Exception as exc:
        logger.exception("event=auth.project.share.error")
        return JsonResponse({"error": str(exc)}, status=400)


@require_http_methods(["POST"])
def auth_project_unshare(request):
    try:
        user_email = _require_authenticated_email(request)
        payload = {}
        if request.body:
            try:
                payload = json.loads(request.body.decode("utf-8"))
            except Exception:
                payload = {}
        project_id = (payload.get("projectId") or request.POST.get("projectId") or "").strip()
        if not project_id:
            raise ValueError("projectId is required.")
        try:
            uuid.UUID(project_id)
        except ValueError as exc:
            raise ValueError("projectId must be a valid UUID.") from exc

        bucket = _storage_bucket()
        accounts = _read_accounts(bucket)
        account = _get_account(accounts, user_email)
        if account is None:
            raise ValueError("User account does not exist.")
        projects = _get_project_map(account, user_email, PROJECT_PERMISSION_OWNER)
        entry = projects.get(project_id)
        if not isinstance(entry, dict):
            raise ValueError("Project not found.")
        if entry.get("permission") != PROJECT_PERMISSION_OWNER:
            raise PermissionError("Only owner can unshare this project.")

        share = entry.get("share")
        token = str((share or {}).get("token") or "").strip()
        entry["share"] = {"enabled": False, "token": token}
        if token:
            shares = _get_shares_map(accounts)
            shares.pop(token, None)
        _write_accounts(bucket, accounts)

        return JsonResponse(
            {
                "ok": True,
                "projectId": project_id,
                "user": _build_account_response(user_email, account),
            }
        )
    except Exception as exc:
        logger.exception("event=auth.project.unshare.error")
        return JsonResponse({"error": str(exc)}, status=400)


@require_http_methods(["POST"])
def auth_project_accept_share(request):
    try:
        user_email = _require_authenticated_email(request)
        payload = {}
        if request.body:
            try:
                payload = json.loads(request.body.decode("utf-8"))
            except Exception:
                payload = {}
        token = (payload.get("token") or request.POST.get("token") or "").strip()
        if not token:
            raise ValueError("token is required.")

        bucket = _storage_bucket()
        accounts = _read_accounts(bucket)
        shares = _get_shares_map(accounts)
        share = shares.get(token)
        if not isinstance(share, dict) or not share.get("enabled"):
            return JsonResponse({"error": "Invalid or expired share link."}, status=404)

        project_id = str(share.get("projectId") or "").strip()
        owner_email = _normalize_email(share.get("ownerEmail") or "")
        if not project_id or not owner_email:
            return JsonResponse({"error": "Invalid share payload."}, status=400)

        owner_account = _get_account(accounts, owner_email)
        if owner_account is None:
            return JsonResponse({"error": "Share owner account not found."}, status=404)
        owner_projects = _get_project_map(owner_account, owner_email, PROJECT_PERMISSION_OWNER)
        owner_entry = owner_projects.get(project_id)
        if not isinstance(owner_entry, dict):
            return JsonResponse({"error": "Shared project no longer exists."}, status=404)
        owner_share = owner_entry.get("share") or {}
        if not owner_share.get("enabled") or str(owner_share.get("token") or "") != token:
            return JsonResponse({"error": "Share link is no longer active."}, status=404)

        viewer_account = _get_account(accounts, user_email)
        if viewer_account is None:
            raise ValueError("User account does not exist.")
        viewer_projects = _get_project_map(viewer_account, user_email, PROJECT_PERMISSION_OWNER)
        if _normalize_email(user_email) == owner_email:
            # Owner opening own link: keep owner role.
            viewer_projects[project_id] = owner_entry
        else:
            viewer_projects[project_id] = {
                "name": owner_entry.get("name", f"Project {project_id[:8]}"),
                "owner": owner_email,
                "permission": PROJECT_PERMISSION_VIEWER,
                "share": {"enabled": False, "token": ""},
            }
        _write_accounts(bucket, accounts)

        request.session["session_id"] = project_id
        request.session["spec_class"] = None
        request.session["spec_methods"] = None

        return JsonResponse(
            {
                "ok": True,
                "projectId": project_id,
                "permission": viewer_projects[project_id].get("permission", PROJECT_PERMISSION_VIEWER),
                "user": _build_account_response(user_email, viewer_account),
            }
        )
    except Exception as exc:
        logger.exception("event=auth.project.accept_share.error")
        return JsonResponse({"error": str(exc)}, status=400)
# endregion


# region UI Page View
@require_http_methods(["GET"])
def index(request):
    return render(
        request,
        "ui/index.html",
        {
            "session_id": request.session.get("session_id"),
            "user_email": request.session.get("user_email", ""),
            "user_name": request.session.get("user_name", ""),
        },
    )
# endregion


# region GCS CRUD Endpoints (Session Scoped)
@require_http_methods(["GET"])
def gcs_list_files(request):
    try:
        session_id = _require_session_id(request)
        prefix = request.GET.get("prefix", "uploads/")
        scoped_prefix = _scoped_blob_name(session_id, _uploads_relative_path(prefix))
        bucket = _storage_bucket()
        blobs = bucket.list_blobs(prefix=scoped_prefix)
        files = []
        for blob in blobs:
            files.append(
                {
                    "name": blob.name,
                    "relativePath": blob.name[len(session_id) + 1 :],
                    "size": blob.size,
                    "contentType": blob.content_type,
                    "updated": blob.updated.isoformat() if blob.updated else None,
                }
            )
        return JsonResponse({"sessionId": session_id, "prefix": scoped_prefix, "files": files})
    except Exception as exc:
        logger.exception("event=gcs.list.error")
        return JsonResponse({"error": str(exc)}, status=400)


@require_http_methods(["POST"])
def gcs_upload_file(request):
    try:
        session_id = _require_session_id(request, require_write=True)
        file_obj = request.FILES.get("file")
        if not file_obj:
            raise ValueError("No file provided.")
        file_name = request.POST.get("filename", file_obj.name)
        if not file_name:
            raise ValueError("filename is required.")

        bucket, ticket_payload = _load_ticket_or_error(session_id)
        if _uploads_locked(bucket, ticket_payload):
            return JsonResponse({"error": "Uploads are locked while job is running."}, status=409)

        kind_value = request.POST.get("kind")
        kind = UploadKind(kind_value) if kind_value else _infer_upload_kind(file_name)
        folder = _uploads_relative_path(request.POST.get("folder") or _folder_for_kind(kind))
        relative_path = f"{_sanitize_relative_path(folder).rstrip('/')}/{file_name}"
        blob_name = _scoped_blob_name(session_id, relative_path)

        content = file_obj.read()
        if content is None:
            content = b""
        runtime_info = None
        if kind in (UploadKind.SPEC_CLASS, UploadKind.SPEC_JAR):
            runtime_info = _detect_runtime_from_artifact(file_name, content, kind)

        blob = bucket.blob(blob_name)
        blob.upload_from_string(
            content,
            content_type=file_obj.content_type or "application/octet-stream",
        )

        ticket_uploads = ticket_payload["ticket"].setdefault("uploads", [])
        ticket_uploads = [u for u in ticket_uploads if u.get("gcsUri") != f"gs://{bucket.name}/{blob_name}"]
        ticket_uploads.append(
            Upload(
                upload_id=str(uuid.uuid4()),
                kind=kind,
                filename=file_name,
                gcs_uri=f"gs://{bucket.name}/{blob_name}",
            ).to_dict()
        )
        ticket_payload["ticket"]["uploads"] = ticket_uploads
        ticket_payload["updatedAt"] = _now_iso()
        _write_json_blob(bucket, _ticket_blob_name(session_id), ticket_payload)

        return JsonResponse(
            {
                "sessionId": session_id,
                "bucket": bucket.name,
                "name": blob_name,
                "relativePath": relative_path,
                "gcsUri": f"gs://{bucket.name}/{blob_name}",
                "kind": kind.value,
                "runtime": runtime_info,
                "supportedJavaVersions": SUPPORTED_JAVA_VERSIONS,
            },
            status=201,
        )
    except Exception as exc:
        logger.exception("event=gcs.upload.error")
        return JsonResponse(
            {
                "error": str(exc),
                "supportedJavaVersions": SUPPORTED_JAVA_VERSIONS,
            },
            status=400,
        )


@require_http_methods(["GET"])
def gcs_download_file(request):
    try:
        session_id = _require_session_id(request)
        relative_path = _uploads_relative_path(request.GET.get("path", ""))
        blob_name = _scoped_blob_name(session_id, relative_path)

        bucket = _storage_bucket()
        blob = bucket.blob(blob_name)
        if not blob.exists():
            return JsonResponse({"error": "File not found."}, status=404)
        blob.reload()
        blob_size = int(blob.size or 0)
        if blob_size > APP_ENGINE_PROXY_MAX_DOWNLOAD_BYTES:
            return JsonResponse(
                {
                    "error": (
                        "File is too large to download through App Engine proxy. "
                        f"size={blob_size} bytes, limit={APP_ENGINE_PROXY_MAX_DOWNLOAD_BYTES} bytes."
                    ),
                    "code": "FILE_TOO_LARGE_PROXY",
                    "sizeBytes": blob_size,
                    "limitBytes": APP_ENGINE_PROXY_MAX_DOWNLOAD_BYTES,
                    "gcsUri": f"gs://{bucket.name}/{blob_name}",
                },
                status=413,
            )

        data = blob.download_as_bytes()
        response = HttpResponse(
            data,
            content_type=blob.content_type or "application/octet-stream",
        )
        response["Content-Disposition"] = (
            f'attachment; filename="{PurePosixPath(relative_path).name}"'
        )
        return response
    except Exception as exc:
        logger.exception("event=gcs.download.error")
        return JsonResponse({"error": str(exc)}, status=500)


@require_http_methods(["DELETE"])
def gcs_delete_file(request):
    try:
        session_id = _require_session_id(request, require_write=True)
        relative_path = _uploads_relative_path(request.GET.get("path", ""))
        blob_name = _scoped_blob_name(session_id, relative_path)

        bucket, ticket_payload = _load_ticket_or_error(session_id)
        if _uploads_locked(bucket, ticket_payload):
            return JsonResponse({"error": "Uploads are locked while job is running."}, status=409)

        blob = bucket.blob(blob_name)
        if not blob.exists():
            return JsonResponse({"error": "File not found."}, status=404)
        blob.delete()

        target_uri = f"gs://{bucket.name}/{blob_name}"
        ticket_uploads = ticket_payload["ticket"].get("uploads", [])
        ticket_payload["ticket"]["uploads"] = [u for u in ticket_uploads if u.get("gcsUri") != target_uri]
        ticket_payload["updatedAt"] = _now_iso()
        _write_json_blob(bucket, _ticket_blob_name(session_id), ticket_payload)

        return JsonResponse({"sessionId": session_id, "deleted": blob_name})
    except Exception as exc:
        logger.exception("event=gcs.delete.error")
        return JsonResponse({"error": str(exc)}, status=400)

# endregion


# region Session Workflow Endpoints
@require_http_methods(["POST"])
def workflow_create_session(request):
    try:
        user_email = _require_authenticated_email(request)
        body_data = {}
        if request.body:
            try:
                body_data = json.loads(request.body.decode("utf-8"))
            except Exception:
                body_data = {}
        project_name = (body_data.get("projectName") or request.POST.get("projectName") or "").strip()

        session_id = str(uuid.uuid4())
        request.session["session_id"] = session_id
        request.session["spec_class"] = None
        request.session["spec_methods"] = None

        bucket = _storage_bucket()
        for keep_blob in _session_subfolders(session_id):
            bucket.blob(keep_blob).upload_from_string("", content_type="text/plain")

        ticket_payload = _default_ticket_payload(session_id)
        _write_json_blob(bucket, _ticket_blob_name(session_id), ticket_payload)
        account = _attach_project_to_user(
            bucket,
            user_email,
            session_id,
            project_name or f"Project {datetime.now().strftime('%Y-%m-%d %H:%M')}",
        )
        request.session["user_name"] = account.get("name", "")

        return JsonResponse(
            {
                "sessionId": session_id,
                "jobId": ticket_payload.get("ticket", {}).get("jobId", session_id),
                "projectName": account.get("projects", {}).get(session_id, ""),
                "bucket": bucket.name,
                "ticketPath": _ticket_blob_name(session_id),
                "state": "DRAFT",
            },
            status=201,
        )
    except Exception as exc:
        logger.exception("event=workflow.session.create.error")
        return JsonResponse({"error": str(exc)}, status=400)


@require_http_methods(["GET"])
def workflow_get_session_state(request):
    try:
        session_id = _require_session_id(request)
        user_email = _require_authenticated_email(request)
        bucket, ticket_payload = _load_ticket_or_error(session_id)
        access = _get_project_access(bucket, user_email, session_id) or {}
        files = []
        for prefix in [f"{session_id}/uploads/", f"{session_id}/outputs/"]:
            for blob in bucket.list_blobs(prefix=prefix):
                if blob.name.endswith("/.keep"):
                    continue
                files.append(
                    {
                        "name": blob.name,
                        "relativePath": blob.name[len(session_id) + 1 :],
                        "gcsUri": f"gs://{bucket.name}/{blob.name}",
                    "size": blob.size,
                    "contentType": blob.content_type,
                    "updated": blob.updated.isoformat() if blob.updated else None,
                }
            )

        status_payload = _status_payload_if_any(bucket, session_id)
        compact_status_payload = _compact_job_status_for_state(status_payload)
        worker_state = status_payload.get("state") if status_payload else None
        uploads_locked = _uploads_locked(bucket, ticket_payload)
        return JsonResponse(
            {
                "sessionId": session_id,
                "jobId": ticket_payload.get("ticket", {}).get("jobId", session_id),
                "ticket": ticket_payload,
                "workerState": worker_state,
                "permission": access.get("permission", PROJECT_PERMISSION_OWNER),
                "jobStatus": compact_status_payload,
                "uploadsLocked": uploads_locked,
                "files": files,
            }
        )
    except Exception as exc:
        logger.exception("event=workflow.session.state.error")
        return JsonResponse({"error": str(exc)}, status=400)


@require_http_methods(["POST"])
def workflow_start_job(request):
    try:
        session_id = _require_session_id(request, require_write=True)
        bucket, ticket_payload = _load_ticket_or_error(session_id)
        if _uploads_locked(bucket, ticket_payload):
            return JsonResponse({"error": "Job already running for this session."}, status=409)
        existing_state = _worker_state_if_any(bucket, session_id)
        if existing_state in ("QUEUED", "RUNNING"):
            return JsonResponse({"error": "Job already queued or running for this session."}, status=409)

        action_val = request.POST.get("action")
        body_data = {}
        seed_makers = []
        datamorphisms = []
        metamorphisms = []
        test_set_filters = []
        strategy = "1stOrderComplete"
        iterations = 1
        steps = 1
        mutant_ratio = 1
        remove_ratio = 1
        fitness_change_rate = 0.05
        num_start_points = 1
        num_pairs = 1
        mid_method_name = "mid"
        walk_methods = []
        test_set_metrics_name = "default"
        test_case_metrics_name = "default"
        measure_metric = None
        walk_names = None
        recipe_name = "FULL_PIPELINE"
        adaptive = False
        adaptive_max_cycles = 0
        adaptive_metric_threshold = 0.0
        adaptive_metric_name = "default"
        recipe_start_phase = ""
        recipe_stop_after_phase = ""
        queue_mode = "WHOLE"
        step_action = ""
        step_timeout_ms = 300000
        idempotency_key = ""
        parallel_execute_force = False
        required_shard = ""
        job_type = ""
        if request.body:
            try:
                body_data = json.loads(request.body.decode("utf-8"))
            except Exception:
                body_data = {}

            if not action_val:
                action_val = body_data.get("action")

            seed_makers = _read_list_of_strings(body_data.get("seedMakers"), "seedMakers")
            datamorphisms = _read_list_of_strings(body_data.get("datamorphisms"), "datamorphisms")
            metamorphisms = _read_list_of_strings(body_data.get("metamorphisms"), "metamorphisms")
            test_set_filters = _read_list_of_strings(body_data.get("testSetFilters"), "testSetFilters")
            strategy = _normalize_strategy(body_data.get("strategy", strategy))

            iterations = body_data.get("iterations", iterations)
            steps = body_data.get("steps", steps)
            mutant_ratio = body_data.get("mutantRatio", mutant_ratio)
            remove_ratio = body_data.get("removeRatio", remove_ratio)
            fitness_change_rate = body_data.get("fitnessChangeRate", fitness_change_rate)
            num_start_points = body_data.get("numStartPoints", num_start_points)
            num_pairs = body_data.get("numPairs", num_pairs)
            mid_method_name = body_data.get("midMethodName", mid_method_name)
            walk_names = body_data.get("walkMethods")
            test_set_metrics_name = body_data.get("testSetMetricsName", test_set_metrics_name)
            test_case_metrics_name = body_data.get("testCaseMetricsName", test_case_metrics_name)
            measure_metric = body_data.get("measureMetric")
            recipe_name = body_data.get("recipe", recipe_name)
            adaptive = body_data.get("adaptive", adaptive)
            adaptive_max_cycles = body_data.get("adaptiveMaxCycles", adaptive_max_cycles)
            adaptive_metric_threshold = body_data.get("adaptiveMetricThreshold", adaptive_metric_threshold)
            adaptive_metric_name = body_data.get("adaptiveMetricName", adaptive_metric_name)
            recipe_start_phase = body_data.get("recipeStartPhase", recipe_start_phase)
            recipe_stop_after_phase = body_data.get("recipeStopAfterPhase", recipe_stop_after_phase)
            queue_mode = body_data.get("queueMode", queue_mode)
            step_action = body_data.get("stepAction", step_action)
            step_timeout_ms = body_data.get("stepTimeoutMs", step_timeout_ms)
            idempotency_key = body_data.get("idempotencyKey", idempotency_key)
            parallel_execute_force = body_data.get("parallelExecuteForce", parallel_execute_force)
            required_shard = body_data.get("requiredShard", required_shard)
            job_type = body_data.get("jobType", job_type)

            walk_methods = _read_list_of_strings(walk_names if walk_names is not None else walk_methods, "walkMethods")
            if strategy in {"directedWalk", "randomWalk"} and not walk_methods:
                raise ValueError("walkMethods is required for directed/random walk strategies.")
            if strategy == "randomTarget" and num_pairs is None:
                raise ValueError("numPairs is required for randomTarget strategy.")
            iterations = _read_positive_int(iterations, "iterations", 1)
            steps = _read_positive_int(steps, "steps", 1)
            mutant_ratio = _read_positive_int(mutant_ratio, "mutantRatio", 1)
            remove_ratio = _read_positive_int(remove_ratio, "removeRatio", 1)
            fitness_change_rate = _read_non_negative_float(fitness_change_rate, "fitnessChangeRate", 0.05, 0.0)
            num_start_points = _read_positive_int(num_start_points, "numStartPoints", 1)
            num_pairs = _read_positive_int(num_pairs, "numPairs", 1)
            if not isinstance(mid_method_name, str):
                raise ValueError("midMethodName must be a string.")
            if not isinstance(test_set_metrics_name, str):
                raise ValueError("testSetMetricsName must be a string.")
            if not isinstance(test_case_metrics_name, str):
                raise ValueError("testCaseMetricsName must be a string.")
            if measure_metric is not None and not isinstance(measure_metric, str):
                raise ValueError("measureMetric must be a string.")
            if recipe_name is not None and not isinstance(recipe_name, str):
                raise ValueError("recipe must be a string.")
            if adaptive_metric_name is not None and not isinstance(adaptive_metric_name, str):
                raise ValueError("adaptiveMetricName must be a string.")
            if recipe_start_phase is not None and not isinstance(recipe_start_phase, str):
                raise ValueError("recipeStartPhase must be a string.")
            if recipe_stop_after_phase is not None and not isinstance(recipe_stop_after_phase, str):
                raise ValueError("recipeStopAfterPhase must be a string.")
            if queue_mode is not None and not isinstance(queue_mode, str):
                raise ValueError("queueMode must be a string.")
            if step_action is not None and not isinstance(step_action, str):
                raise ValueError("stepAction must be a string.")
            if idempotency_key is not None and not isinstance(idempotency_key, str):
                raise ValueError("idempotencyKey must be a string.")
            if required_shard is not None and not isinstance(required_shard, str):
                raise ValueError("requiredShard must be a string.")
            if job_type is not None and not isinstance(job_type, str):
                raise ValueError("jobType must be a string.")
            adaptive_max_cycles = _read_positive_int(adaptive_max_cycles, "adaptiveMaxCycles", 0, 0)
            adaptive_metric_threshold = _read_non_negative_float(adaptive_metric_threshold, "adaptiveMetricThreshold", 0.0, 0.0)
            step_timeout_ms = _read_positive_int(step_timeout_ms, "stepTimeoutMs", 300000, 1)
            if isinstance(adaptive, str):
                adaptive = adaptive.strip().lower() in {"1", "true", "yes", "on"}
            else:
                adaptive = bool(adaptive)
            if isinstance(parallel_execute_force, str):
                parallel_execute_force = parallel_execute_force.strip().lower() in {"1", "true", "yes", "on"}
            else:
                parallel_execute_force = bool(parallel_execute_force)

        if action_val:
            try:
                ticket_payload["ticket"]["action"] = JobAction(action_val).value
            except ValueError:
                return JsonResponse({"error": f"Invalid action: {action_val}"}, status=400)
        else:
            ticket_payload["ticket"]["action"] = ticket_payload["ticket"].get("action", JobAction.EXECUTE.value)
        resolved_action = ticket_payload["ticket"]["action"]

        if not _has_upload_kind(ticket_payload, UploadKind.SPEC_CLASS):
            raise ValueError("Upload at least one SPEC_CLASS file before running a step.")

        ticket_payload["ticket"]["params"] = {}
        params = ticket_payload["ticket"]["params"]
        detected_runtime = _detect_runtime_from_ticket_uploads(bucket, ticket_payload)
        if detected_runtime is None:
            raise ValueError("Could not detect Java runtime from uploaded SPEC_CLASS/SPEC_JAR files.")

        auto_required_shard = detected_runtime["requiredShard"]
        manual_required_shard = (required_shard or "").strip()
        if manual_required_shard and manual_required_shard.lower() != auto_required_shard.lower():
            raise ValueError(
                f"requiredShard '{manual_required_shard}' does not match detected shard "
                f"'{auto_required_shard}' from uploaded bytecode."
            )
        resolved_required_shard = manual_required_shard or auto_required_shard
        resolved_job_type = (job_type or "").strip() or resolved_required_shard

        params["detectedClassMajorVersion"] = detected_runtime["classMajorVersion"]
        params["detectedJavaVersion"] = detected_runtime["javaVersion"]
        params["requiredShard"] = resolved_required_shard
        params["jobType"] = resolved_job_type

        if seed_makers:
            params["seedMakers"] = seed_makers
        if datamorphisms:
            params["datamorphisms"] = datamorphisms
        if metamorphisms:
            params["metamorphisms"] = metamorphisms
        if test_set_filters:
            params["testSetFilters"] = test_set_filters
        if datamorphisms or resolved_action in {"MUTATE", "DIRECTED_WALK", "RANDOM_WALK", "RANDOM_TARGET", "GA_OPTIMIZE_FILTER", "GA_OPTIMIZE_WEAKEST_REMOVAL", "GA_OPTIMIZE_RANDOM_REMOVAL", "GA_OPTIMIZE_STRONGEST_MUTATE"}:
            params["strategy"] = strategy
            params["iterations"] = iterations
            params["steps"] = steps
            params["mutantRatio"] = mutant_ratio
            params["removeRatio"] = remove_ratio
            params["fitnessChangeRate"] = fitness_change_rate
            params["numStartPoints"] = num_start_points
            params["numPairs"] = num_pairs
            params["midMethodName"] = (mid_method_name or "mid").strip() or "mid"
            params["testSetMetricsName"] = (test_set_metrics_name or "default").strip() or "default"
            params["testCaseMetricsName"] = (test_case_metrics_name or "default").strip() or "default"
            if walk_methods:
                params["walkMethods"] = walk_methods
            if resolved_action in {"GA_OPTIMIZE_FILTER", "GA_OPTIMIZE_WEAKEST_REMOVAL", "GA_OPTIMIZE_RANDOM_REMOVAL", "GA_OPTIMIZE_STRONGEST_MUTATE"}:
                params["seedMakers"] = seed_makers
        if resolved_action == "MEASURE" or "testSetMetricsName" in body_data:
            params["testSetMetricsName"] = (test_set_metrics_name or "default").strip() or "default"
        if resolved_action == "MEASURE" and measure_metric:
            params["testSetMetricsName"] = measure_metric.strip() or "default"
        if resolved_action in {"GA_OPTIMIZE_WEAKEST_REMOVAL", "GA_OPTIMIZE_STRONGEST_MUTATE"} or (
            resolved_action.startswith("GA_") and "testCaseMetricsName" in body_data
        ):
            params["testCaseMetricsName"] = (test_case_metrics_name or "default").strip() or "default"
        if resolved_action == "EXECUTE":
            recipe_clean = (recipe_name or "FULL_PIPELINE").strip() or "FULL_PIPELINE"
            params["recipe"] = recipe_clean
            params["adaptive"] = adaptive
            params["adaptiveMaxCycles"] = adaptive_max_cycles
            params["adaptiveMetricThreshold"] = adaptive_metric_threshold
            params["adaptiveMetricName"] = (adaptive_metric_name or test_set_metrics_name or "default").strip() or "default"
            if recipe_start_phase:
                params["recipeStartPhase"] = recipe_start_phase.strip()
            if recipe_stop_after_phase:
                params["recipeStopAfterPhase"] = recipe_stop_after_phase.strip()
            params["queueMode"] = (queue_mode or "WHOLE").strip().upper() or "WHOLE"
            if step_action:
                params["stepAction"] = step_action.strip()
            params["stepTimeoutMs"] = step_timeout_ms
            if idempotency_key:
                params["idempotencyKey"] = idempotency_key.strip()
            if parallel_execute_force:
                params["parallelExecuteForce"] = True
            if recipe_clean.lower().replace("_", "").replace("-", "").replace(" ", "") == "explorationrandomwalk":
                params["strategy"] = "randomWalk"
            params["executeChunkSize"] = EXECUTE_TICKET_POOL_LIMIT
            pool_size = _count_temp_mts_cases(bucket, session_id)
            if isinstance(pool_size, int) and pool_size > 0:
                params["detectedPoolSize"] = pool_size
                if pool_size > EXECUTE_TICKET_POOL_LIMIT:
                    # Backend prepares range ticket bounds; worker executes in chunked ranges.
                    params["startIndex"] = 0
                    params["endIndex"] = pool_size
                    params["chunkingEnabled"] = True
                else:
                    params.pop("startIndex", None)
                    params.pop("endIndex", None)
                    params["chunkingEnabled"] = False

        if resolved_action == "MAKE_SEEDS" and not seed_makers:
            raise ValueError("seedMakers is required for MAKE_SEEDS.")
        if resolved_action == "MUTATE" and not datamorphisms:
            raise ValueError("datamorphisms is required for MUTATE.")
        if resolved_action == "FILTER" and not test_set_filters:
            raise ValueError("testSetFilters is required for FILTER.")
        if resolved_action == "CHECK_METAMORPHISMS" and not metamorphisms:
            raise ValueError("metamorphisms is required for CHECK_METAMORPHISMS.")
        if resolved_action in {"DIRECTED_WALK", "RANDOM_WALK"} and not walk_methods:
            raise ValueError("walkMethods is required for directed/random walk actions.")
        if resolved_action == "RANDOM_TARGET" and not str(mid_method_name).strip():
            raise ValueError("midMethodName is required for RANDOM_TARGET.")
        if resolved_action in {"GA_OPTIMIZE_FILTER", "GA_OPTIMIZE_WEAKEST_REMOVAL", "GA_OPTIMIZE_RANDOM_REMOVAL", "GA_OPTIMIZE_STRONGEST_MUTATE"} and not datamorphisms:
            raise ValueError("datamorphisms is required for GA optimize actions.")

        job_id = ticket_payload.get("ticket", {}).get("jobId", session_id)
        # Best-effort stale lock cleanup before publishing a new run.
        _clear_job_lock(bucket, job_id)
        ticket_payload["state"] = "QUEUED"
        ticket_payload["submitted"] = True
        ticket_payload["uploadsLocked"] = True
        ticket_payload["submittedAt"] = _now_iso()
        ticket_payload["updatedAt"] = ticket_payload["submittedAt"]

        status_payload = _build_queued_status_payload(job_id)
        _clear_cancel_marker(bucket, session_id)
        _write_json_blob(bucket, _status_blob_name(session_id), status_payload)
        _write_json_blob(bucket, _ticket_blob_name(session_id), ticket_payload)
        message_id = _publish_job_ticket(ticket_payload)

        return JsonResponse(
            {
                "sessionId": session_id,
                "jobId": job_id,
                "state": ticket_payload["state"],
                "uploadsLocked": True,
                "messageId": message_id,
                "statusPath": _status_blob_name(session_id),
            }
        )
    except Exception as exc:
        logger.exception("event=workflow.job.start.error")
        # Do not force-overwrite persisted status/ticket as FAILED for start validation errors.
        # Worker-owned execution status should remain intact so users can continue manual workflows.
        return JsonResponse({"error": str(exc)}, status=400)


@require_http_methods(["POST"])
def workflow_cancel_job(request):
    try:
        session_id = _require_session_id(request, require_write=True)
        bucket, ticket_payload = _load_ticket_or_error(session_id)
        worker_state = _worker_state_if_any(bucket, session_id)
        if worker_state not in {"QUEUED", "RUNNING"}:
            return JsonResponse({"error": "No queued/running job to cancel."}, status=409)

        marker_blob = bucket.blob(_cancel_blob_name(session_id))
        marker_blob.upload_from_string(_now_iso(), content_type="text/plain")

        now = _now_iso()
        job_id = ticket_payload.get("ticket", {}).get("jobId", session_id)
        status_payload = _status_payload_if_any(bucket, session_id) or _build_queued_status_payload(
            job_id
        )
        status_payload["state"] = "PAUSED"
        status_payload["phase"] = "PAUSED"
        status_payload["errorSummary"] = "Job cancelled by user request."
        timestamps = status_payload.get("timestamps") or {}
        timestamps["updatedAt"] = now
        timestamps["finishedAt"] = now
        status_payload["timestamps"] = timestamps
        log_summary = status_payload.get("logSummary") or {}
        log_summary["lastMessage"] = "Job cancelled by user request."
        status_payload["logSummary"] = log_summary
        _write_json_blob(bucket, _status_blob_name(session_id), status_payload)

        ticket_payload["cancelRequested"] = True
        ticket_payload["state"] = "PAUSED"
        ticket_payload["submitted"] = False
        ticket_payload["uploadsLocked"] = False
        ticket_payload["updatedAt"] = now
        _write_json_blob(bucket, _ticket_blob_name(session_id), ticket_payload)
        # Release stale lock immediately for future submissions in this session.
        _clear_job_lock(bucket, job_id)

        return JsonResponse(
            {
                "sessionId": session_id,
                "jobId": job_id,
                "workerState": "PAUSED",
                "cancelRequested": True,
                "uploadsLocked": False,
            }
        )
    except Exception as exc:
        logger.exception("event=workflow.job.cancel.error")
        return JsonResponse({"error": str(exc)}, status=400)


@require_http_methods(["POST"])
def workflow_clear_progress(request):
    try:
        session_id = _require_session_id(request, require_write=True)
        bucket, ticket_payload = _load_ticket_or_error(session_id)
        if _uploads_locked(bucket, ticket_payload):
            return JsonResponse({"error": "Cannot clear progress while job is running."}, status=409)

        _clear_session_outputs(bucket, session_id)

        ticket_payload["state"] = "DRAFT"
        ticket_payload["submitted"] = False
        ticket_payload["uploadsLocked"] = False
        ticket_payload["submittedAt"] = None
        ticket_payload.pop("cancelRequested", None)
        ticket_payload["updatedAt"] = _now_iso()
        _write_json_blob(bucket, _ticket_blob_name(session_id), ticket_payload)

        return JsonResponse(
            {
                "sessionId": session_id,
                "jobId": ticket_payload.get("ticket", {}).get("jobId", session_id),
                "state": "DRAFT",
                "uploadsLocked": False,
                "cleared": True,
            }
        )
    except Exception as exc:
        logger.exception("event=workflow.clear_progress.error")
        return JsonResponse({"error": str(exc)}, status=400)


@require_http_methods(["GET"])
def workflow_replay(request):
    try:
        session_id = _require_session_id(request)
        user_email = _require_authenticated_email(request)
        bucket, ticket_payload = _load_ticket_or_error(session_id)
        access = _get_project_access(bucket, user_email, session_id) or {}
        status_payload = _status_payload_if_any(bucket, session_id) or {}
        timeline = _load_replay_iterations(bucket, session_id, status_payload)

        return JsonResponse(
            {
                "sessionId": session_id,
                "jobId": ticket_payload.get("ticket", {}).get("jobId", session_id),
                "state": status_payload.get("state"),
                "permission": access.get("permission", PROJECT_PERMISSION_OWNER),
                "timeline": timeline,
            }
        )
    except Exception as exc:
        logger.exception("event=workflow.replay.error")
        return JsonResponse({"error": str(exc)}, status=400)


@require_http_methods(["POST"])
def workflow_load_session(request):
    try:
        user_email = _require_authenticated_email(request)
        session_id = _extract_session_id_from_request(request)
        if not session_id:
            raise ValueError("sessionId is required.")
        try:
            uuid.UUID(session_id)
        except ValueError as exc:
            raise ValueError("sessionId must be a valid UUID.") from exc

        bucket = _storage_bucket()
        ticket_payload = _read_json_blob(bucket, _ticket_blob_name(session_id))
        if ticket_payload is None:
            return JsonResponse({"error": "Session not found."}, status=404)
        if not _user_has_project_access(bucket, user_email, session_id):
            return JsonResponse({"error": "You do not have access to this project."}, status=403)

        request.session["session_id"] = session_id
        request.session["spec_class"] = None
        request.session["spec_methods"] = None

        status_payload = _status_payload_if_any(bucket, session_id)
        compact_status_payload = _compact_job_status_for_state(status_payload)
        worker_state = status_payload.get("state") if status_payload else None
        uploads_locked = _uploads_locked(bucket, ticket_payload)
        access = _get_project_access(bucket, user_email, session_id) or {}
        return JsonResponse(
            {
                "sessionId": session_id,
                "jobId": ticket_payload.get("ticket", {}).get("jobId", session_id),
                "ticket": ticket_payload,
                "workerState": worker_state,
                "permission": access.get("permission", PROJECT_PERMISSION_OWNER),
                "jobStatus": compact_status_payload,
                "uploadsLocked": uploads_locked,
            }
        )
    except Exception as exc:
        logger.exception("event=workflow.session.load.error")
        return JsonResponse({"error": str(exc)}, status=400)
# endregion
