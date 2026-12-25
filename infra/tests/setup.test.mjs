import assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import { read, short, template } from './templates.mjs';

const app = template('app');
const { Resources } = app;
const distribution = Resources.Distribution.Properties.DistributionConfig;

describe('the back end', () => {
  const { Properties } = Resources.BackEnd;
  const variables = Properties.Environment.Variables;

  it('runs with the live settings, and the adapter knows the app’s own addresses', () => {
    const direct = read('backend/src/main/java/discinventory/release/DirectRuns.java');

    assert.equal(variables.SPRING_PROFILES_ACTIVE, 'live');
    for (const [name, address] of [
      ['AWS_LWA_SNAPSTART_BEFORE_CHECKPOINT_PATH', '/internal/before-copy'],
      ['AWS_LWA_SNAPSTART_AFTER_RESTORE_PATH', '/internal/after-copy'],
      ['AWS_LWA_PASS_THROUGH_PATH', '/internal/self-check'],
    ]) {
      assert.equal(variables[name], address);
      assert.ok(direct.includes(`"${address}"`), address);
    }
    assert.equal(variables.AWS_LWA_READINESS_CHECK_PATH, '/api/health');
    assert.ok(
      read('backend/src/main/resources/application.properties').includes(
        `server.port=${variables.AWS_LWA_PORT}`,
      ),
    );
    // Neither a secret nor a private setting may be here: they are read while the app runs.
    assert.ok(Object.keys(variables).every((name) => /^(AWS_|SPRING_PROFILES_ACTIVE)/.test(name)));
  });

  it('stops later than the app itself, and CloudFront waits longer still', () => {
    const origin = distribution.Origins.find(({ Id }) => Id === 'back-end');

    assert.equal(Properties.Timeout, 35);
    assert.equal(origin.CustomOriginConfig.OriginReadTimeout, 45);
    assert.equal(origin.CustomOriginConfig.OriginProtocolPolicy, 'https-only');
  });

  it('is the kind that releases upload', () => {
    assert.deepEqual(Properties.Architectures, ['arm64']);
    assert.match(Properties.Layers[0]['Fn::Sub'], /LambdaAdapterLayerArm64:30$/);
    assert.match(read('scripts/release/lib/back-end.mjs'), /'--architectures',\s*'arm64'/);
    assert.equal(Properties.FunctionName, 'disc-inventory');
    assert.deepEqual(Properties.SnapStart, { ApplyOn: 'PublishedVersions' });
  });

  it('is told every setting it reads, by the names it uses', () => {
    const names = [
      ...read('backend/src/main/java/discinventory/settings/Setting.java').matchAll(
        /\("([a-z-]+)"\)/g,
      ),
    ];
    const folder = /settings\.folder=(\S+)/.exec(
      read('backend/src/main/resources/application-live.properties'),
    )[1];
    const readable = Resources.BackEndRole.Properties.Policies[0].PolicyDocument.Statement.find(
      ({ Action }) => Action === 'ssm:GetParameters',
    ).Resource.map(short);

    assert.equal(names.length, 6);
    assert.deepEqual(
      readable.sort(),
      names.map(([, name]) => `ssm:parameter${folder}/${name}`).sort(),
    );
  });

  it('keeps its log for 30 days', () => {
    assert.equal(Resources.BackEndLog.Properties.RetentionInDays, 30);
  });
});

describe('CloudFront', () => {
  it('sends only /api/ to the back end, never stores it, and serves only the pages bucket', () => {
    const [api, ...others] = distribution.CacheBehaviors;

    assert.deepEqual(others, []);
    assert.equal(api.PathPattern, '/api/*');
    assert.equal(api.TargetOriginId, 'back-end');
    assert.equal(api.CachePolicyId, '4135ea2d-6df8-44a3-9df3-4b5a84be39ad');
    assert.equal(distribution.DefaultCacheBehavior.TargetOriginId, 'pages');
    assert.deepEqual(distribution.Origins.map(({ Id }) => Id).sort(), ['back-end', 'pages']);
    assert.ok(!JSON.stringify(distribution).includes('PackagesBucket'));
    assert.ok(distribution.Origins.every((origin) => origin.OriginAccessControlId));
  });

  it('fits the free plan: AWS’s own policies, HTTPS, a firewall, and functions of its own', () => {
    const own = ['CachePolicy', 'OriginRequestPolicy', 'ResponseHeadersPolicy', 'KeyValueStore'];

    for (const { Type } of Object.values(Resources)) {
      assert.ok(!own.some((name) => Type === `AWS::CloudFront::${name}`), Type);
    }
    assert.deepEqual(distribution.WebACLId, { Ref: 'FirewallArn' });
    assert.equal(distribution.DefaultCacheBehavior.ViewerProtocolPolicy, 'redirect-to-https');
    assert.equal(distribution.CacheBehaviors[0].ViewerProtocolPolicy, 'https-only');
    const plan = template('plan').Resources.FreePlan.Properties;
    assert.equal(plan.PlanTier, 'FREE');
    assert.deepEqual(plan.ResourceArns, [{ Ref: 'DistributionArn' }, { Ref: 'FirewallArn' }]);
  });

  it('has a firewall that blocks over 100 back end requests in 5 minutes from one address', () => {
    const [rule, ...others] = template('firewall').Resources.Firewall.Properties.Rules;
    const limit = rule.Statement.RateBasedStatement;

    assert.deepEqual(others, []);
    assert.deepEqual(rule.Action, { Block: {} });
    assert.equal(limit.Limit, 100);
    assert.equal(limit.EvaluationWindowSec, 300);
    assert.equal(limit.AggregateKeyType, 'IP');
    assert.equal(limit.ScopeDownStatement.ByteMatchStatement.SearchString, '/api');
  });
});

describe('the off switch', () => {
  const alarms = {
    TooManyRunsAlarm: ['Invocations', 300, 200],
    TooMuchRunTimeAlarm: ['Duration', 3600, 480_000],
  };

  for (const [name, [metric, period, threshold]] of Object.entries(alarms)) {
    it(`is started by ${name}, which goes back to normal once the app is off`, () => {
      const alarm = Resources[name].Properties;

      assert.equal(alarm.MetricName, metric);
      assert.equal(alarm.Statistic, 'Sum');
      assert.equal(alarm.Period, period);
      assert.equal(alarm.Threshold, threshold);
      assert.equal(alarm.TreatMissingData, 'notBreaching');
      assert.ok(read('scripts/release/owner-actions.mjs').includes(`'${alarm.AlarmName}'`));
      const { EventPattern, Targets } = Resources.SwitchOffOnFlood.Properties;
      assert.ok(EventPattern.resources.some((arn) => short(arn) === `${name}.Arn`));
      assert.deepEqual(EventPattern.detail, { state: { value: ['ALARM'] } });
      assert.deepEqual(
        Targets.map(({ Arn }) => Arn),
        [{ Ref: 'OffSwitch' }],
      );
    });
  }

  it('allows the back end 0 copies, and emails the owner whether that worked or not', () => {
    const { StartAt, States } = Resources.OffSwitch.Properties.Definition;
    const off = States[StartAt];

    assert.match(off.Resource['Fn::Sub'], /:aws-sdk:lambda:putFunctionConcurrency$/);
    assert.deepEqual(off.Parameters, {
      FunctionName: { Ref: 'BackEnd' },
      ReservedConcurrentExecutions: 0,
    });
    assert.deepEqual(off.Catch[0].ErrorEquals, ['States.ALL']);
    for (const [next, subject] of [
      [off.Next, /switched itself off/],
      [off.Catch[0].Next, /could NOT/],
    ]) {
      assert.match(States[next].Resource['Fn::Sub'], /:sns:publish$/);
      assert.deepEqual(States[next].Parameters.TopicArn, { Ref: 'Emails' });
      assert.match(States[next].Parameters.Subject, subject);
    }
    assert.ok(!JSON.stringify(States).includes('lambda:invoke'));
  });
});

describe('emails to the owner', () => {
  it('are sent for repeated errors, which are counted by the words the app writes', () => {
    const words = JSON.parse(Resources.UnexpectedErrors.Properties.FilterPattern);
    const [status, code] = words.split(' ');
    const answers = read('backend/src/main/java/discinventory/web/ErrorAnswers.java');

    assert.equal(status, '500');
    assert.ok(answers.includes(`"${code}"`));
    assert.ok(answers.includes('"{} {} failed: {} {}: {}"'));
    for (const name of ['UnexpectedErrorsAlarm', 'CrashesAlarm']) {
      const alarm = Resources[name].Properties;
      assert.equal(alarm.Threshold, 5);
      assert.equal(alarm.Period, 900);
      assert.equal(alarm.TreatMissingData, 'notBreaching');
      assert.deepEqual(alarm.AlarmActions, [{ Ref: 'Emails' }]);
    }
  });

  it('are sent at $4 spent and $7 expected, for the whole account', () => {
    const budget = Resources.MonthlyCost.Properties;

    assert.equal(budget.Budget.CostFilters, undefined);
    assert.deepEqual(
      budget.NotificationsWithSubscribers.map(({ Notification }) => [
        Notification.NotificationType,
        Notification.Threshold,
        Notification.ThresholdType,
      ]),
      [
        ['ACTUAL', 4, 'ABSOLUTE_VALUE'],
        ['FORECASTED', 7, 'ABSOLUTE_VALUE'],
      ],
    );
  });
});

describe('the setup files', () => {
  it('hold no private value, and hide those that are typed in', () => {
    for (const name of ['OwnerEmail', 'DatabaseHost']) {
      assert.equal(app.Parameters[name].NoEcho, true);
      assert.equal(app.Parameters[name].Default, undefined);
    }
    for (const part of ['storage', 'firewall', 'app', 'plan']) {
      const text = read(`infra/${part}.yaml`);
      const numbers = (text.match(/\b\d{12}\b/g) ?? []).filter((id) => id !== '753240598075');
      assert.deepEqual(numbers, [], 'an account number, other than that of the adapter’s makers');
      assert.doesNotMatch(text, /[\w.]+@[\w-]+\.(com|net|org)|rds\.amazonaws\.com/);
    }
  });

  it('use GitHub’s sign-in provider from the migrations setup, and do not make another', () => {
    assert.ok(!Object.values(Resources).some(({ Type }) => Type === 'AWS::IAM::OIDCProvider'));
  });
});
