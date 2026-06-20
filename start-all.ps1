Write-Host "Building and starting full DSS stack (infra + services + frontend)..." -ForegroundColor Cyan
docker compose up -d --build
Write-Host ""
Write-Host "Services:" -ForegroundColor Green
Write-Host "  Frontend:    http://localhost:5174"
Write-Host "  API Gateway: http://localhost:8080"
Write-Host "  RabbitMQ UI: http://localhost:15672 (guest/guest)"
Write-Host "  MinIO UI:    http://localhost:9001 (minioadmin/minioadmin)"
Write-Host "  Kibana:      http://localhost:5601"
Write-Host ""
Write-Host "Run E2E tests: .\scripts\test-e2e.ps1"
Write-Host "First startup may take several minutes for Maven builds."
