# AWS setup

What the live app runs on, as CloudFormation files. They are applied by hand, with the owner's OK.
GitHub never gets the power to change them.

| File | Region | Makes |
|---|---|---|
| `storage.yaml` | us-east-2 | Two private buckets: page files, and packaged back ends with the list of releases |
| `firewall.yaml` | us-east-1 | A limit of 100 back end requests in 5 minutes from one address |
| `app.yaml` | us-east-2 | The back end, CloudFront, the off switch, emails, and what GitHub may do |
| `plan.yaml` | us-east-1 | Joins CloudFront's Free plan |
| `browser-headers.json` | | The browser protection headers, shared by the back end and CloudFront |
| `github-migrations-role.yaml` | us-east-2 | Made earlier, for migrations. `app.yaml` uses its GitHub sign-in provider, so never delete it while the app is live |

`./scripts/check.sh setup` checks all of this without contacting AWS.

## First setup

Do these in order. Each step prints what the next ones need.

**1. GitHub's approvals, before anything can use them.** In the repo's settings, add two
environments, `production` and `owner-actions`. For each: require the owner's review, and allow
only the branch `main`. Do this **before** merging the release workflows. GitHub makes a missing
environment by itself, without any protection.

**2. Merge.** Migration `V6` reaches Aurora by itself.

**3. Storage, and the first package.**

```bash
aws cloudformation deploy --region us-east-2 --stack-name disc-inventory-storage \
  --template-file infra/storage.yaml
aws cloudformation describe-stacks --region us-east-2 --stack-name disc-inventory-storage \
  --query 'Stacks[0].Outputs' --output table

./scripts/check.sh
./scripts/release/package.sh 0-0000000
aws s3 cp backend/target/release/package.zip s3://PACKAGES_BUCKET/setup/first-package.zip
```

**4. Firewall.**

```bash
aws cloudformation deploy --region us-east-1 --stack-name disc-inventory-firewall \
  --template-file infra/firewall.yaml
aws cloudformation describe-stacks --region us-east-1 --stack-name disc-inventory-firewall \
  --query 'Stacks[0].Outputs' --output table
```

**5. The app.** This takes several minutes. AWS then emails the owner to confirm the address for
warnings; none arrive before that.

```bash
aws cloudformation deploy --region us-east-2 --stack-name disc-inventory-app \
  --template-file infra/app.yaml --capabilities CAPABILITY_IAM --parameter-overrides \
  PagesBucket=... PackagesBucket=... FirewallArn=... \
  DatabaseHost=... DbClusterResourceId=... OwnerEmail=...
aws cloudformation describe-stacks --region us-east-2 --stack-name disc-inventory-app \
  --query 'Stacks[0].Outputs' --output table
```

**6. The Free plan, right away.** Until then CloudFront's firewall is charged by the hour.

```bash
aws cloudformation deploy --region us-east-1 --stack-name disc-inventory-plan \
  --template-file infra/plan.yaml --parameter-overrides DistributionArn=... FirewallArn=...
```

**7. Try the off switch.** AWS may refuse 0 copies while the account's limit is 10. **If this fails,
stop: the app must not open without its off switch.**

```bash
aws lambda put-function-concurrency --region us-east-2 --function-name disc-inventory \
  --reserved-concurrent-executions 0
aws lambda delete-function-concurrency --region us-east-2 --function-name disc-inventory
```

**8. Google.** The owner registers the app with Google as a web application, with these two return
addresses:

- `LIVE_ADDRESS/api/sign-in/return`
- `http://localhost:8080/api/sign-in/return`, for the owner's computer

**9. Private settings.** In the AWS console, Systems Manager, Parameter Store, us-east-2, the owner
adds these three. Choose the type **SecureString** and the default key.

| Name | Value |
|---|---|
| `/disc-inventory/owner-email` | The only Google account that may use the app |
| `/disc-inventory/google-client-id` | From step 8 |
| `/disc-inventory/google-client-secret` | From step 8 |

**10. GitHub's secrets.** They belong to the environments, not to the repo.

| Environment | Secrets |
|---|---|
| `production` | `RELEASE_ROLE_ARN`, `LIVE_ADDRESS`, `PAGES_BUCKET`, `PACKAGES_BUCKET` |
| `owner-actions` | `OWNER_ACTIONS_ROLE_ARN` |

Then add the repo **variable** `LIVE_APP_READY` with the value `true`. The release workflows do
nothing without it.

**11. The encryption secret.** Run "Owner's actions" on GitHub and choose "End all sign-ins". The
first time, this makes the secret.

**12. The first release.** Merge something to `main`, or run "App checks" again there. Approve the
release, then sign in at the live address, see the list and sign out.

## Changing the setup later

```bash
./scripts/setup/preview.sh                      # for app.yaml
./scripts/setup/preview.sh firewall us-east-1   # for another part
```

It shows what would change, and stops if that would touch the back end's code or what `live` points
at. Only releases may change those: `app.yaml` goes on naming the first package and version, and
CloudFormation leaves alone what did not change in the file. Never change `FirstPackage`.

To take a change back, put the file back as it was and do the same again.

## Trying the flood stop

The firewall stops one computer before the off switch is reached, so run the back end directly, 201
times within 5 minutes. This asks only for the health check, which never wakes Aurora:

```bash
request='{"version":"2.0","routeKey":"$default","rawPath":"/api/health","rawQueryString":"",
  "headers":{"host":"localhost"},"isBase64Encoded":false,"requestContext":{"accountId":"anonymous",
  "apiId":"test","domainName":"localhost","domainPrefix":"test","requestId":"test",
  "routeKey":"$default","stage":"$default","time":"01/Jan/2027:00:00:00 +0000","timeEpoch":0,
  "http":{"method":"GET","path":"/api/health","protocol":"HTTP/1.1","sourceIp":"127.0.0.1",
  "userAgent":"flood-test"}}}'
for run in $(seq 201); do
  aws lambda invoke --region us-east-2 --function-name disc-inventory:live \
    --cli-binary-format raw-in-base64-out --payload "$request" /dev/null >/dev/null
done
```

An email says that the app switched itself off. Once the alarm is back to normal, "Turn the app back
on" works again. Try all of it twice.

## Risks to know about

- **Released code can read the app's secrets.** The release role cannot, but the code it uploads
  can. The owner's approval is the real lock.
- **A stranger with many addresses can switch the app off**, but cannot run up a bill or reach data.
- **AWS's limit of 10 copies for this account must stay.** A higher one makes a flood cost more
  before it is stopped.

## Removing everything

Aurora, its migrations and `github-migrations-role.yaml` are not part of this, and stay.

1. Delete the variable `LIVE_APP_READY` on GitHub.
2. Empty both buckets.
3. Delete the stacks in this order: `disc-inventory-plan` (us-east-1), `disc-inventory-app`
   (us-east-2), `disc-inventory-firewall` (us-east-1), `disc-inventory-storage` (us-east-2).
4. Delete the four settings typed in or made by hand: `owner-email`, `google-client-id`,
   `google-client-secret` and `encryption-secret`, all under `/disc-inventory/`.
5. Delete the app's registration at Google.
6. A new migration can remove `inventory_app`.
