# 🚀 K3s Enterprise CI/CD Pipeline

![GitHub Actions](https://img.shields.io/badge/github%20actions-%232671E5.svg?style=for-the-badge&logo=githubactions&logoColor=white)
![Kubernetes](https://img.shields.io/badge/kubernetes-326ce5.svg?style=for-the-badge&logo=kubernetes&logoColor=white)
![Docker](https://img.shields.io/badge/docker-%230db7ed.svg?style=for-the-badge&logo=docker&logoColor=white)
![Azure](https://img.shields.io/badge/azure-%230072C6.svg?style=for-the-badge&logo=microsoftazure&logoColor=white)
![Spring](https://img.shields.io/badge/spring-%236DB33F.svg?style=for-the-badge&logo=spring&logoColor=white)
![Java](https://img.shields.io/badge/java-%23ED8B00.svg?style=for-the-badge&logo=openjdk&logoColor=white)

> Push code to `main` → Docker image builds automatically → K3s deploys with zero downtime → self-healing cluster keeps **3 replicas** running at all times.

> 📝 Before you start, replace all `<PLACEHOLDER>` values in this guide with your actual values.
---

## 📋 Table of Contents

- [Architecture Overview](#architecture-overview)
- [Deployment Workflow](#deployment-workflow)
- [Prerequisites](#prerequisites)
- [Configuration Placeholders](#configuration-placeholders)
- [Step 1 – Azure Networking](#step-1--azure-networking)
- [Step 2 – Server Initialization](#step-2--server-initialization)
- [Step 3 – Project Structure](#step-3--project-structure)
- [Step 4 – Application Source Code](#step-4--application-source-code)
- [Step 5 – Kubernetes Manifests](#step-5--kubernetes-manifests)
- [Step 6 – GitHub Actions Pipeline](#step-6--github-actions-cicd-pipeline)
- [Step 7 – Launch & Verify](#step-7--launch--verify)

---

## Architecture Overview

```
Developer → GitHub (push to main)
              ↓
        GitHub Actions
        ├── Build JAR (Maven)
        ├── Build Docker Image
        ├── Push to Docker Hub
        └── kubectl apply → Azure VM (K3s)
                              ↓
                    K3s Rolling Update
                    3 Replicas (Auto-Healing)
                    NodePort → Public IP
```

| Component | Technology |
|---|---|
| Cloud Provider | Azure VM (Standard B1s or higher) |
| Kubernetes | K3s (lightweight distribution) |
| CI/CD | GitHub Actions |
| Containerization | Docker + Docker Hub |
| Application | Spring Boot (Java 17) |
| Service Exposure | NodePort |
| Auto-Healing | Kubernetes Deployment replicas |

---

## Deployment Workflow

1. **Code Commit** – Developer pushes to `main` branch
2. **CI Build** – GitHub Actions sets up JDK 17 and builds the JAR with Maven
3. **Containerize** – Docker image built and tagged with the Git commit SHA
4. **Registry Push** – Image pushed to Docker Hub
5. **Remote Deploy** – GitHub Actions connects to K3s API (port 6443) using stored `KUBECONFIG`
6. **Manifest Inject** – `deployment.yaml` dynamically updated with new image tag via `sed`
7. **Rolling Update** – K3s pulls the new image and maintains 3 healthy replicas

---

## Prerequisites

- Azure VM with a public IP (Standard B1s or higher)
- Docker Hub account
- GitHub repository with Actions enabled
- Java 17 / Maven (for local development)

---

## Configuration Placeholders

Replace these values throughout the setup:

| Placeholder | Example             | Purpose |
|---|---------------------|---|
| `<AZURE_VM_IP>` | `20.xxx.xxx.xxx`    | Public IP of your Azure VM |
| `<VM_USER>` | `azureuser`         | SSH login username |
| `<DOCKER_HUB_USER>` | `dockerhubusername` | Docker Hub username |
| `<APP_NAME>` | `k3s-cicd-app`      | Service/image name |
| `<NODE_PORT>` | `30080`             | External port for app access |

---

## Step 1 – Azure Networking

Open the required ports in **Azure Portal → VM → Networking → Inbound Port Rules**:

| Rule | Port | Protocol | Priority | Name |
|---|---|---|---|---|
| Kubernetes API | `6443` | TCP | 100 | Allow-K8s-API |
| Application | `<NODE_PORT>` | TCP | 110 | Allow-App-Traffic |

> ⚠️ Without these rules, GitHub Actions will fail with `i/o timeout` errors.

---

## Step 2 – Server Initialization

### SSH into the VM
```bash
ssh <VM_USER>@<AZURE_VM_IP>
```

### Update System & Set Hostname
```bash
sudo apt update && sudo apt install -y curl git lsof net-tools
sudo hostnamectl set-hostname <APP_NAME>-vm
```

### Install K3s
The `--tls-san` flag registers your public IP so `kubectl` can connect remotely.
```bash
curl -sfL https://get.k3s.io | sh -s - --tls-san <AZURE_VM_IP>
```

Verify the installation:
```bash
sudo kubectl get nodes
```

### Configure Kubeconfig for Non-Root Access
```bash
mkdir -p ~/.kube
sudo cp /etc/rancher/k3s/k3s.yaml ~/.kube/config
sudo chown $(whoami):$(whoami) ~/.kube/config
chmod 600 ~/.kube/config
```

### Fix TLS for External (GitHub Actions) Access

> 🚨 **Critical** – required for GitHub Actions to reach the K3s API server.

```bash
sed -i "s/127.0.0.1/<AZURE_VM_IP>/g" ~/.kube/config
sed -i '/server: https:\/\/<AZURE_VM_IP>:6443/a \    insecure-skip-tls-verify: true' ~/.kube/config
sed -i '/certificate-authority-data:/d' ~/.kube/config
```

### Open Firewall Ports
```bash
sudo ufw allow 6443/tcp
sudo ufw allow <NODE_PORT>/tcp
sudo ufw --force enable
```

### Save Kubeconfig to GitHub Secrets
```bash
cat ~/.kube/config
```

Copy the full output and save it as a GitHub secret named **`KUBECONFIG`**.

---

## Step 3 – Project Structure

```
k3s-cicd/
├── .github/
│   └── workflows/
│       └── deploy.yml              # CI/CD pipeline definition
├── k8s/
│   ├── deployment.yaml             # Kubernetes Deployment (3 replicas)
│   └── service.yaml                # NodePort Service
├── src/main/java/com/example/k3scicd/
│   ├── controller/
│   │   └── AppController.java      # REST API endpoints
│   └── K3sCicdApp.java             # Spring Boot entry point
├── Dockerfile                      # Container build instructions
└── pom.xml                         # Maven build configuration
```

---

## Step 4 – Application Source Code

**`src/main/java/com/example/k3scicd/controller/AppController.java`**

```java
@RestController
@RequestMapping("/api/v1/app")
public class AppController {

    @GetMapping
    public ResponseEntity<?> get() {
        return new ResponseEntity<>(
            "Java Spring Application Running...",
            HttpStatus.OK
        );
    }

    @PostMapping("/kill")
    public ResponseEntity<?> killApplication() {
        new Thread(() -> {
            try {
                Thread.sleep(3000);
                System.out.println("Killing application...");
                System.exit(0);
            } catch (InterruptedException e) {
                e.printStackTrace();
            }
        }).start();
        return new ResponseEntity<>(
            "Application Killed successfully...",
            HttpStatus.OK
        );
    }
}
```

**`Dockerfile`**

```dockerfile
FROM eclipse-temurin:17-jdk-alpine
WORKDIR /app
COPY target/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
```

---

## Step 5 – Kubernetes Manifests

**`k8s/deployment.yaml`**

```yaml
apiVersion: apps/v1
kind: Deployment
metadata:
  name: <APP_NAME>
spec:
  replicas: 3
  selector:
    matchLabels:
      app: <APP_NAME>
  template:
    metadata:
      labels:
        app: <APP_NAME>
    spec:
      containers:
        - name: <APP_NAME>
          image: DOCKER_IMAGE_TAG     # Replaced dynamically by CI/CD pipeline
          ports:
            - containerPort: 8080
```

**`k8s/service.yaml`**

```yaml
apiVersion: v1
kind: Service
metadata:
  name: <APP_NAME>-service
spec:
  selector:
    app: <APP_NAME>
  type: NodePort
  ports:
    - protocol: TCP
      port: 80
      targetPort: 8080
      nodePort: <NODE_PORT>
```

---

## Step 6 – GitHub Actions CI/CD Pipeline

**`.github/workflows/deploy.yml`**

```yaml
name: CI/CD Production Pipeline

on:
  push:
    branches: [ "main" ]

env:
  IMAGE_NAME: ${{ secrets.DOCKER_USERNAME }}/<APP_NAME>

jobs:
  build-and-deploy:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          java-version: '17'
          distribution: 'temurin'
          cache: maven

      - name: Build JAR
        run: mvn clean package -DskipTests

      - name: Login to Docker Hub
        uses: docker/login-action@v3
        with:
          username: ${{ secrets.DOCKER_USERNAME }}
          password: ${{ secrets.DOCKER_PASSWORD }}

      - name: Build & Push Docker Image
        uses: docker/build-push-action@v5
        with:
          context: .
          push: true
          tags: ${{ env.IMAGE_NAME }}:${{ github.sha }}

      - name: Kubernetes Deploy
        run: |
          mkdir -p ~/.kube
          echo "${{ secrets.KUBECONFIG }}" > ~/.kube/config
          sed -i "s|image: DOCKER_IMAGE_TAG|image: ${{ env.IMAGE_NAME }}:${{ github.sha }}|g" k8s/deployment.yaml
          kubectl apply -f k8s/
          kubectl rollout restart deployment/<APP_NAME>
```

### Required GitHub Secrets

Go to your repo → **Settings → Secrets and variables → Actions** and add:

| Secret | Description |
|---|---|
| `DOCKER_USERNAME` | Your Docker Hub username |
| `DOCKER_PASSWORD` | Your Docker Hub password or access token |
| `KUBECONFIG` | Full output of `cat ~/.kube/config` on the VM |

---

## Step 7 – Launch & Verify

### Deploy
```bash
git add .
git commit -m "Complete K3s CI/CD setup"
git push origin main
```

GitHub Actions triggers automatically. Monitor progress in the **Actions** tab of your repository.

### Verify Endpoints

| Action | Method | URL |
|---|---|---|
| Health check | `GET` | `http://<AZURE_VM_IP>:<NODE_PORT>/api/v1/app` |
| Trigger crash | `POST` | `http://<AZURE_VM_IP>:<NODE_PORT>/api/v1/app/kill` |

### Monitor Auto-Healing in Real Time

Run this on your VM after hitting the `/kill` endpoint:

```bash
kubectl get pods -w
```

K3s detects the crashed pod and automatically provisions a replacement — the cluster returns to **3 running replicas** without any manual intervention.

---

## ✅ What's Automated

| Feature | Status |
|---|---|
| Docker image built & versioned on every push | ✅ |
| Image pushed to Docker Hub with Git SHA tag | ✅ |
| Zero-downtime rolling deployment to K3s | ✅ |
| Auto-healing — crashed pods replaced automatically | ✅ |
| Load balanced across 3 replicas | ✅ |

---

*Built with GitHub Actions · Docker · K3s · Spring Boot · Azure*