# NexusPay Multi-Stage Dockerfiles

All 7 runnable NexusPay microservices share a single DRY multi-stage Dockerfile:
[`service.Dockerfile`](./service.Dockerfile).

- **Build stage:** `maven:3.9.9-eclipse-temurin-21-alpine` with BuildKit Maven cache mount
- **Runtime stage:** `eclipse-temurin:21-jre-alpine`
- **Security:** non-root `appuser:appgroup` (`10001:10001`)
- **JVM sizing:** `-XX:MaxRAMPercentage=75.0 -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError`
- **Health check:** HTTP probe against `/actuator/health`

## Service Mapping

| Service | `SERVICE_NAME` | `SERVER_PORT` |
| --- | --- | --- |
| Config Server | `config-server` | `8888` |
| Discovery Server | `discovery-server` | `8761` |
| Auth Server | `auth-service` | `9000` |
| API Gateway | `api-gateway` | `8080` |
| Ledger Service | `ledger-service` | `8081` |
| Account Query Service | `account-query-service` | `8082` |
| Settlement Batch Service | `settlement-batch-service` | `8083` |

## Build Examples

```powershell
# Single service
docker build -f docker/dockerfiles/service.Dockerfile `
  --build-arg SERVICE_NAME=settlement-batch-service `
  --build-arg SERVER_PORT=8083 `
  -t nexuspay/settlement-batch-service:local .

# All 7 services
@(
  @{ Name = "config-server"; Port = 8888 },
  @{ Name = "discovery-server"; Port = 8761 },
  @{ Name = "auth-service"; Port = 9000 },
  @{ Name = "api-gateway"; Port = 8080 },
  @{ Name = "ledger-service"; Port = 8081 },
  @{ Name = "account-query-service"; Port = 8082 },
  @{ Name = "settlement-batch-service"; Port = 8083 }
) | ForEach-Object {
  docker build -f docker/dockerfiles/service.Dockerfile `
    --build-arg "SERVICE_NAME=$($_.Name)" `
    --build-arg "SERVER_PORT=$($_.Port)" `
    -t "nexuspay/$($_.Name):local" .
}
```
