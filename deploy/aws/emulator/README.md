# Local AWS API emulator

AWS Emulator runs locally on loopback. It does not use the AWS account or create cloud resources. Emulator state is in memory and is cleared when the process stops.

## Install and start

Install AWS's Linux package using the official [Linux instructions](https://docs.aws.amazon.com/emulator/latest/userguide/getting-started-linux.html), or use the installed binary at `~/.local/bin/aws-emulator`. Start it with:

```sh
./deploy/aws/emulator/start.sh
```

It binds to `127.0.0.1:9297`, runs under the systemd user manager with telemetry disabled, and stores local certificates/configuration in `~/.aws/emulator`. For AWS CLI tests, use AWS CLI v2:

```sh
AWS_CLI="$HOME/.local/bin/aws" ./deploy/aws/emulator/test-apis.sh
```

The smoke test checks the health endpoint, calls EKS `ListClusters`, then creates, describes, and deletes a temporary ECR repository entirely in emulator memory. It clears inherited AWS profile and credential variables before making requests.

## Stop

```sh
./deploy/aws/emulator/stop.sh
```

Stopping clears emulated AWS resources. The emulator is useful for API workflows, but does not prove real AWS IAM behavior or production EKS networking, scheduling, storage, or availability. This setup does not create an actual EKS Kubernetes cluster; use `kind` for local Kubernetes manifest and application testing.
