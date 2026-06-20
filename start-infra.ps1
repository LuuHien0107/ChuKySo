Write-Host "Starting full DSS stack with Docker..."
Write-Host "Use .\start-all.ps1 for the same behavior."
docker compose up -d --build
Write-Host "Done. Frontend: http://localhost:5174 | Gateway: http://localhost:8080"
Write-Host "First startup may take several minutes for Maven builds."
