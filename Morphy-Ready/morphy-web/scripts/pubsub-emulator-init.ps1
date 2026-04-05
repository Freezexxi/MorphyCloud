param(
  [string]$ProjectId = "morphy-local",
  [string]$Topic = "morphy-jobs",
  [string]$Subscription = "morphy-worker-sub",
  [string]$HostPort = "localhost:8085"
)

if (-not (Get-Command gcloud -ErrorAction SilentlyContinue)) {
  Write-Error "gcloud is not installed. Install Google Cloud SDK first."
  exit 1
}

$env:CLOUDSDK_CORE_PROJECT = $ProjectId
$env:PUBSUB_EMULATOR_HOST = $HostPort

Write-Host "Creating topic $Topic..."
gcloud pubsub topics create "$Topic" --project="$ProjectId" 2>$null

Write-Host "Creating subscription $Subscription..."
gcloud pubsub subscriptions create "$Subscription" --topic="$Topic" --project="$ProjectId" 2>$null

Write-Host "Pub/Sub emulator resources are ready."
