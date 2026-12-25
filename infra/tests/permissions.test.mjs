import assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import { permissions, short, template } from './templates.mjs';

const app = template('app').Resources;
const storage = template('storage').Resources;

/** Every role, and all it may do. A change here is a change in who can do what. */
const EXPECTED = {
  BackEndRole: [
    'Allow logs:CreateLogStream on logs:log-group:/aws/lambda/disc-inventory:*',
    'Allow logs:PutLogEvents on logs:log-group:/aws/lambda/disc-inventory:*',
    'Allow rds-db:connect on rds-db:dbuser:${DbClusterResourceId}/inventory_app',
    'Allow ssm:GetParameters on ssm:parameter/disc-inventory/database-host',
    'Allow ssm:GetParameters on ssm:parameter/disc-inventory/encryption-secret',
    'Allow ssm:GetParameters on ssm:parameter/disc-inventory/google-client-id',
    'Allow ssm:GetParameters on ssm:parameter/disc-inventory/google-client-secret',
    'Allow ssm:GetParameters on ssm:parameter/disc-inventory/owner-email',
    'Allow ssm:GetParameters on ssm:parameter/disc-inventory/public-address',
  ],
  ReleaseRole: [
    'Allow lambda:DeleteFunction on ${BackEnd.Arn}:*',
    'Allow lambda:GetAlias on ${BackEnd.Arn}:*',
    'Allow lambda:GetAlias on BackEnd.Arn',
    'Allow lambda:GetFunctionConcurrency on BackEnd.Arn',
    'Allow lambda:GetFunctionConfiguration on ${BackEnd.Arn}:*',
    'Allow lambda:GetFunctionConfiguration on BackEnd.Arn',
    'Allow lambda:InvokeFunction on ${BackEnd.Arn}:*',
    'Allow lambda:ListVersionsByFunction on BackEnd.Arn',
    'Allow lambda:PublishVersion on BackEnd.Arn',
    'Allow lambda:UpdateAlias on ${BackEnd.Arn}:*',
    'Allow lambda:UpdateAlias on BackEnd.Arn',
    'Allow lambda:UpdateFunctionCode on BackEnd.Arn',
    'Allow s3:DeleteObject on s3:::${PackagesBucket}/releases/*',
    'Allow s3:DeleteObject on s3:::${PagesBucket}/*',
    'Allow s3:GetObject on s3:::${PackagesBucket}/releases/*',
    'Allow s3:GetObject on s3:::${PagesBucket}/*',
    'Allow s3:ListBucket on s3:::${PackagesBucket}',
    'Allow s3:ListBucket on s3:::${PagesBucket}',
    'Allow s3:PutObject on s3:::${PackagesBucket}/releases/*',
    'Allow s3:PutObject on s3:::${PagesBucket}/*',
  ],
  OwnerActionsRole: [
    'Allow cloudwatch:DescribeAlarms on TooManyRunsAlarm.Arn',
    'Allow cloudwatch:DescribeAlarms on TooMuchRunTimeAlarm.Arn',
    'Allow lambda:DeleteFunctionConcurrency on BackEnd.Arn',
    'Allow lambda:GetFunctionConcurrency on BackEnd.Arn',
    'Allow ssm:PutParameter on ssm:parameter/disc-inventory/encryption-secret',
  ],
  OffSwitchRole: [
    'Allow lambda:PutFunctionConcurrency on BackEnd.Arn',
    'Allow sns:Publish on Emails',
  ],
  FloodRuleRole: ['Allow states:StartExecution on OffSwitch'],
};

describe('permissions', () => {
  it('are given to these roles and no others, and only as inline policies', () => {
    const roles = Object.entries(app).filter(([, { Type }]) => Type.startsWith('AWS::IAM::'));

    assert.deepEqual(roles.map(([name]) => name).sort(), Object.keys(EXPECTED).sort());
    for (const [name, role] of roles) {
      assert.equal(role.Type, 'AWS::IAM::Role', name);
      assert.equal(role.Properties.ManagedPolicyArns, undefined, name);
    }
    for (const part of ['storage', 'firewall', 'plan']) {
      for (const { Type } of Object.values(template(part).Resources)) {
        assert.ok(!Type.startsWith('AWS::IAM::'), part);
      }
    }
  });

  for (const [name, expected] of Object.entries(EXPECTED)) {
    it(`of ${name} are exactly those agreed`, () => {
      assert.deepEqual(permissions(app[name]), [...expected].sort());
    });
  }

  for (const [name, environment] of [
    ['ReleaseRole', 'production'],
    ['OwnerActionsRole', 'owner-actions'],
  ]) {
    it(`of ${name} work only for approved jobs in GitHub's ${environment} environment`, () => {
      const [trust, ...others] = app[name].Properties.AssumeRolePolicyDocument.Statement;

      assert.deepEqual(others, []);
      assert.equal(trust.Action, 'sts:AssumeRoleWithWebIdentity');
      // Exactly this, with no pattern that others could also match.
      assert.deepEqual(trust.Condition, {
        StringEquals: {
          'token.actions.githubusercontent.com:aud': 'sts.amazonaws.com',
          'token.actions.githubusercontent.com:sub': {
            'Fn::Sub': `\${GitHubRepository}:environment:${environment}`,
          },
        },
      });
      const repository = template('app').Parameters.GitHubRepository.Default;
      assert.match(repository, /^repo:[^*]+@\d+\/project-inventory@\d+$/);
    });
  }

  it('to use the back end are given only to this one CloudFront distribution', () => {
    assert.equal(app.BackEndAddress.Properties.AuthType, 'AWS_IAM');
    const given = Object.values(app).filter(({ Type }) => Type === 'AWS::Lambda::Permission');
    assert.deepEqual(given.map(({ Properties }) => Properties.Action).sort(), [
      'lambda:InvokeFunction',
      'lambda:InvokeFunctionUrl',
    ]);
    for (const { Properties } of given) {
      assert.equal(Properties.Principal, 'cloudfront.amazonaws.com');
      assert.equal(
        short(Properties.SourceArn),
        'cloudfront::${AWS::AccountId}:distribution/${Distribution}',
      );
      assert.deepEqual(Properties.FunctionName, { Ref: 'Live' });
    }
  });

  it('to read either bucket are never given to the public', () => {
    for (const bucket of [storage.PagesBucket, storage.PackagesBucket]) {
      assert.deepEqual(bucket.Properties.PublicAccessBlockConfiguration, {
        BlockPublicAcls: true,
        BlockPublicPolicy: true,
        IgnorePublicAcls: true,
        RestrictPublicBuckets: true,
      });
    }
    const allowed = [app.PagesBucketPolicy, storage.PackagesBucketPolicy].flatMap((policy) =>
      policy.Properties.PolicyDocument.Statement.filter(({ Effect }) => Effect === 'Allow'),
    );
    assert.equal(allowed.length, 1);
    assert.deepEqual(allowed[0].Principal, { Service: 'cloudfront.amazonaws.com' });
    assert.equal(allowed[0].Action, 's3:GetObject');
    assert.equal(
      short(allowed[0].Condition.StringEquals['aws:SourceArn']),
      'cloudfront::${AWS::AccountId}:distribution/${Distribution}',
    );
  });
});
