$ErrorActionPreference = "Stop"

$caseStudyDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = Resolve-Path (Join-Path $caseStudyDir "..\..")
$classPath = @(
    (Join-Path $repoRoot "src")
    (Join-Path $repoRoot "morphy-worker\target\classes")
) -join ";"

Push-Location $caseStudyDir
try {
    Get-ChildItem -Path $caseStudyDir -Filter "*.class" -File -ErrorAction SilentlyContinue |
        Remove-Item -Force
    javac -cp $classPath -d $caseStudyDir Trigonometrics.java TrigonometricsTestSpec.java SimpleTrigonometricsTestSpec.java
} finally {
    Pop-Location
}

Write-Host "Compiled trigonometric case-study classes"
