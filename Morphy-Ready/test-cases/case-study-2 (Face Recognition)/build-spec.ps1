$ErrorActionPreference = "Stop"

$caseStudyDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = Resolve-Path (Join-Path $caseStudyDir "..\..")
$sourceRoot = Join-Path $repoRoot "Face Recognition\FaceTest\picture"
$originalSource = Join-Path $sourceRoot "Original"
$noBeardSource = Join-Path $sourceRoot "No_Beard"
$dataRoot = Join-Path $caseStudyDir "data"
$originalTarget = Join-Path $dataRoot "original"
$noBeardTarget = Join-Path $dataRoot "no_beard"

New-Item -ItemType Directory -Force -Path $originalTarget | Out-Null
New-Item -ItemType Directory -Force -Path $noBeardTarget | Out-Null

$selected = Get-ChildItem -Path $originalSource -File -Filter *.png |
    Sort-Object Name |
    Select-Object -First 20

if (-not $selected) {
    throw "No original PNG files found in '$originalSource'."
}

$manifest = New-Object System.Collections.Generic.List[string]
foreach ($item in $selected) {
    $paired = Join-Path $noBeardSource $item.Name
    if (-not (Test-Path $paired)) {
        throw "Matching No_Beard file missing for $($item.Name)."
    }
    Copy-Item -LiteralPath $item.FullName -Destination (Join-Path $originalTarget $item.Name) -Force
    Copy-Item -LiteralPath $paired -Destination (Join-Path $noBeardTarget $item.Name) -Force
    $manifest.Add($item.Name)
}

$manifestPath = Join-Path $caseStudyDir "selected-images.txt"
[System.IO.File]::WriteAllLines($manifestPath, $manifest, [System.Text.UTF8Encoding]::new($false))

$sourceFile = Join-Path $caseStudyDir "FaceRecognitionTestSpec.java"
$classPath = @(
    (Join-Path $repoRoot "src")
    (Join-Path $repoRoot "morphy-worker\target\classes")
) -join ";"
Push-Location $caseStudyDir
try {
    Get-ChildItem -Path $caseStudyDir -Filter "FaceRecognitionTestSpec*.class" -File -ErrorAction SilentlyContinue |
        Remove-Item -Force
    javac -cp $classPath -d $caseStudyDir FaceRecognitionTestSpec.java
} finally {
    Pop-Location
}

Write-Host "Prepared staged data and compiled FaceRecognitionTestSpec.class"
