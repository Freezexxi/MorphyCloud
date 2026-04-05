param(
  [string]$ProjectId = "morphy-local",
  [string]$HostPort = "localhost:8085"
)

if (-not (Get-Command gcloud -ErrorAction SilentlyContinue)) {
  Write-Error "gcloud is not installed. Install Google Cloud SDK first."
  exit 1
}

$env:CLOUDSDK_CORE_PROJECT = $ProjectId
$env:PUBSUB_EMULATOR_HOST = $HostPort

Write-Host "Starting Pub/Sub emulator on $HostPort for project $ProjectId..."
gcloud beta emulators pubsub start --project="$ProjectId" --host-port="$HostPort"
