from __future__ import annotations

# region Imports
from dataclasses import dataclass, field
from datetime import datetime, timezone
from enum import Enum
from typing import Any, Optional
# endregion


# region Datetime Helpers
def _to_iso(value: Optional[datetime]) -> Optional[str]:
    if value is None:
        return None
    if value.tzinfo is None:
        value = value.replace(tzinfo=timezone.utc)
    return value.isoformat().replace("+00:00", "Z")


def _from_iso(value: Optional[str]) -> Optional[datetime]:
    if not value:
        return None
    if value.endswith("Z"):
        value = value[:-1] + "+00:00"
    return datetime.fromisoformat(value)
# endregion


# region Enums
class UploadKind(str, Enum):
    SPEC_JAR = "SPEC_JAR"
    SPEC_CLASS = "SPEC_CLASS"
    DATA_CSV = "DATA_CSV"
    DATA_FILE = "DATA_FILE"


class DiscoveryMode(str, Enum):
    AUTO = "AUTO"
    EXPLICIT = "EXPLICIT"


class JobState(str, Enum):
    QUEUED = "QUEUED"
    RUNNING = "RUNNING"
    PAUSED = "PAUSED"
    COMPLETED = "COMPLETED"
    DONE = "DONE"
    FAILED = "FAILED"


class ProcessStatus(str, Enum):
    PENDING = "PENDING"
    RUNNING = "RUNNING"
    SUCCESS = "SUCCESS"
    FAILED = "FAILED"
    SKIPPED = "SKIPPED"


class ArtifactType(str, Enum):
    LOG = "LOG"
    TEST_SET = "TEST_SET"
    METRICS = "METRICS"
    REPORT = "REPORT"
    OTHER = "OTHER"


class JobAction(str, Enum):
    ANALYZE_SPEC = "ANALYZE_SPEC"
    MAKE_SEEDS = "MAKE_SEEDS"
    CHECK_METAMORPHISMS = "CHECK_METAMORPHISMS"
    MUTATE = "MUTATE"
    FILTER = "FILTER"
    EXECUTE = "EXECUTE"
    DIRECTED_WALK = "DIRECTED_WALK"
    RANDOM_WALK = "RANDOM_WALK"
    RANDOM_TARGET = "RANDOM_TARGET"
    MEASURE = "MEASURE"
    SAVE_STATE = "SAVE_STATE"
    LOAD_STATE = "LOAD_STATE"
    GA_OPTIMIZE_FILTER = "GA_OPTIMIZE_FILTER"
    GA_OPTIMIZE_WEAKEST_REMOVAL = "GA_OPTIMIZE_WEAKEST_REMOVAL"
    GA_OPTIMIZE_RANDOM_REMOVAL = "GA_OPTIMIZE_RANDOM_REMOVAL"
    GA_OPTIMIZE_STRONGEST_MUTATE = "GA_OPTIMIZE_STRONGEST_MUTATE"
# endregion


# region JobTicket Models
@dataclass
class Upload:
    upload_id: str
    kind: UploadKind
    filename: str
    gcs_uri: str

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "Upload":
        return cls(
            upload_id=data["uploadId"],
            kind=UploadKind(data["kind"]),
            filename=data["filename"],
            gcs_uri=data["gcsUri"],
        )

    def to_dict(self) -> dict[str, Any]:
        return {
            "uploadId": self.upload_id,
            "kind": self.kind.value,
            "filename": self.filename,
            "gcsUri": self.gcs_uri,
        }


@dataclass
class Execution:
    discovery_mode: DiscoveryMode = DiscoveryMode.AUTO
    workspace_prefix: Optional[str] = None
    output_prefix: Optional[str] = None

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "Execution":
        return cls(
            discovery_mode=DiscoveryMode(data.get("discoveryMode", DiscoveryMode.AUTO.value)),
            workspace_prefix=data.get("workspacePrefix"),
            output_prefix=data.get("outputPrefix"),
        )

    def to_dict(self) -> dict[str, Any]:
        return {
            "discoveryMode": self.discovery_mode.value,
            "workspacePrefix": self.workspace_prefix,
            "outputPrefix": self.output_prefix,
        }


@dataclass
class JobTicket:
    job_id: str
    version: str = "1.0"
    created_at: datetime = field(default_factory=lambda: datetime.now(timezone.utc))
    preset: str = "default-morph"
    action: JobAction = JobAction.EXECUTE
    params: dict[str, Any] = field(default_factory=dict)
    uploads: list[Upload] = field(default_factory=list)
    execution: Execution = field(default_factory=Execution)

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "JobTicket":
        return cls(
            version=data.get("version", "1.0"),
            job_id=data["jobId"],
            created_at=_from_iso(data.get("createdAt")) or datetime.now(timezone.utc),
            preset=data.get("preset", "default-morph"),
            action=JobAction(data.get("action", JobAction.EXECUTE.value)),
            params=data.get("params") or {},
            uploads=[Upload.from_dict(item) for item in data.get("uploads", [])],
            execution=Execution.from_dict(data.get("execution") or {}),
        )

    def to_dict(self) -> dict[str, Any]:
        return {
            "version": self.version,
            "jobId": self.job_id,
            "createdAt": _to_iso(self.created_at),
            "preset": self.preset,
            "action": self.action.value,
            "params": self.params,
            "uploads": [upload.to_dict() for upload in self.uploads],
            "execution": self.execution.to_dict(),
        }
# endregion


# region JobStatus Models
@dataclass
class WorkerInfo:
    worker_id: Optional[str] = None
    lock_uri: Optional[str] = None

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "WorkerInfo":
        return cls(worker_id=data.get("workerId"), lock_uri=data.get("lockUri"))

    def to_dict(self) -> dict[str, Any]:
        return {"workerId": self.worker_id, "lockUri": self.lock_uri}


@dataclass
class ResolvedPlan:
    spec_class_name: Optional[str] = None
    command_preset: Optional[str] = None
    total_iterations: Optional[int] = None

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "ResolvedPlan":
        return cls(
            spec_class_name=data.get("specClassName"),
            command_preset=data.get("commandPreset"),
            total_iterations=data.get("totalIterations"),
        )

    def to_dict(self) -> dict[str, Any]:
        return {
            "specClassName": self.spec_class_name,
            "commandPreset": self.command_preset,
            "totalIterations": self.total_iterations,
        }


@dataclass
class Progress:
    completed_iterations: int = 0
    total_iterations: int = 0
    percent: int = 0

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "Progress":
        return cls(
            completed_iterations=data.get("completedIterations", 0),
            total_iterations=data.get("totalIterations", 0),
            percent=data.get("percent", 0),
        )

    def to_dict(self) -> dict[str, Any]:
        return {
            "completedIterations": self.completed_iterations,
            "totalIterations": self.total_iterations,
            "percent": self.percent,
        }


@dataclass
class Artifact:
    type: ArtifactType
    format: str
    uri: str

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "Artifact":
        return cls(type=ArtifactType(data["type"]), format=data["format"], uri=data["uri"])

    def to_dict(self) -> dict[str, Any]:
        return {"type": self.type.value, "format": self.format, "uri": self.uri}


@dataclass
class Iteration:
    index: int
    status: ProcessStatus
    started_at: Optional[datetime] = None
    ended_at: Optional[datetime] = None
    summary: Optional[str] = None
    produced_ids: Optional[list[str]] = None
    failures: Optional[list[str]] = None
    next_actions: Optional[list[str]] = None
    details: Optional[dict[str, Any]] = None
    artifacts: list[Artifact] = field(default_factory=list)

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "Iteration":
        return cls(
            index=data["index"],
            status=ProcessStatus(data["status"]),
            started_at=_from_iso(data.get("startedAt")),
            ended_at=_from_iso(data.get("endedAt")),
            summary=data.get("summary"),
            produced_ids=data.get("producedIds") or None,
            failures=data.get("failures") or None,
            next_actions=data.get("nextActions") or None,
            details=data.get("details") or None,
            artifacts=[Artifact.from_dict(item) for item in data.get("artifacts", [])],
        )

    def to_dict(self) -> dict[str, Any]:
        return {
            "index": self.index,
            "status": self.status.value,
            "startedAt": _to_iso(self.started_at),
            "endedAt": _to_iso(self.ended_at),
            "summary": self.summary,
            "producedIds": self.produced_ids,
            "failures": self.failures,
            "nextActions": self.next_actions,
            "details": self.details,
            "artifacts": [artifact.to_dict() for artifact in self.artifacts],
        }


@dataclass
class LogSummary:
    last_message: Optional[str] = None
    line_count: int = 0
    tail: list[str] = field(default_factory=list)

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "LogSummary":
        return cls(
            last_message=data.get("lastMessage"),
            line_count=data.get("lineCount", 0),
            tail=data.get("tail", []),
        )

    def to_dict(self) -> dict[str, Any]:
        return {
            "lastMessage": self.last_message,
            "lineCount": self.line_count,
            "tail": self.tail,
        }


@dataclass
class Timestamps:
    queued_at: Optional[datetime] = None
    started_at: Optional[datetime] = None
    updated_at: Optional[datetime] = None
    finished_at: Optional[datetime] = None

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "Timestamps":
        return cls(
            queued_at=_from_iso(data.get("queuedAt")),
            started_at=_from_iso(data.get("startedAt")),
            updated_at=_from_iso(data.get("updatedAt")),
            finished_at=_from_iso(data.get("finishedAt")),
        )

    def to_dict(self) -> dict[str, Any]:
        return {
            "queuedAt": _to_iso(self.queued_at),
            "startedAt": _to_iso(self.started_at),
            "updatedAt": _to_iso(self.updated_at),
            "finishedAt": _to_iso(self.finished_at),
        }


@dataclass
class JobStatus:
    job_id: str
    state: JobState
    version: str = "1.0"
    phase: Optional[str] = None
    status_version: int = 0
    worker: WorkerInfo = field(default_factory=WorkerInfo)
    resolved_plan: ResolvedPlan = field(default_factory=ResolvedPlan)
    progress: Progress = field(default_factory=Progress)
    iterations: list[Iteration] = field(default_factory=list)
    log_summary: LogSummary = field(default_factory=LogSummary)
    error_summary: Optional[str] = None
    timestamps: Timestamps = field(default_factory=Timestamps)

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "JobStatus":
        return cls(
            version=data.get("version", "1.0"),
            job_id=data["jobId"],
            state=JobState(data["state"]),
            phase=data.get("phase"),
            status_version=data.get("statusVersion", 0),
            worker=WorkerInfo.from_dict(data.get("worker") or {}),
            resolved_plan=ResolvedPlan.from_dict(data.get("resolvedPlan") or {}),
            progress=Progress.from_dict(data.get("progress") or {}),
            iterations=[Iteration.from_dict(item) for item in data.get("iterations", [])],
            log_summary=LogSummary.from_dict(data.get("logSummary") or {}),
            error_summary=data.get("errorSummary"),
            timestamps=Timestamps.from_dict(data.get("timestamps") or {}),
        )

    def to_dict(self) -> dict[str, Any]:
        return {
            "version": self.version,
            "jobId": self.job_id,
            "state": self.state.value,
            "phase": self.phase,
            "statusVersion": self.status_version,
            "worker": self.worker.to_dict(),
            "resolvedPlan": self.resolved_plan.to_dict(),
            "progress": self.progress.to_dict(),
            "iterations": [iteration.to_dict() for iteration in self.iterations],
            "logSummary": self.log_summary.to_dict(),
            "errorSummary": self.error_summary,
            "timestamps": self.timestamps.to_dict(),
        }

    def to_compact_dict(self) -> dict[str, Any]:
        # Remove null values for cleaner transport/storage payloads.
        def _compact(value: Any) -> Any:
            if isinstance(value, dict):
                return {k: _compact(v) for k, v in value.items() if v is not None}
            if isinstance(value, list):
                return [_compact(v) for v in value]
            return value

        return _compact(self.to_dict())
# endregion
