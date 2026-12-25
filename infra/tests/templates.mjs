import { readFileSync } from 'node:fs';
import { parse } from 'yaml';

const ROOT = new URL('../../', import.meta.url);

/** The short forms CloudFormation understands, such as !Ref and !Sub. */
const SHORT_FORMS = ['Ref', 'Sub', 'GetAtt', 'Select', 'Split'].flatMap((name) => {
  const full = name === 'Ref' ? name : `Fn::${name}`;
  return [
    { tag: `!${name}`, resolve: (text) => ({ [full]: text }) },
    { tag: `!${name}`, collection: 'seq', resolve: (list) => ({ [full]: list.toJSON() }) },
  ];
});

export function read(path) {
  return readFileSync(new URL(path, ROOT), 'utf8');
}

export function template(name) {
  return parse(read(`infra/${name}.yaml`), { customTags: SHORT_FORMS });
}

export function workflow(name) {
  return parse(read(`.github/workflows/${name}.yml`));
}

/** A resource's address or name in short, such as "BackEnd.Arn" or "${PagesBucket}/*". */
export function short(value) {
  const text = value.Ref ?? value['Fn::GetAtt'] ?? value['Fn::Sub'] ?? value;
  return text
    .replace('arn:${AWS::Partition}:', '')
    .replace('${AWS::Region}:${AWS::AccountId}:', '');
}

/** Everything a role may do, one line for each action and resource. */
export function permissions(role) {
  const lines = [];
  for (const policy of role.Properties.Policies) {
    for (const { Effect, Action, Resource, ...more } of policy.PolicyDocument.Statement) {
      for (const action of [Action].flat()) {
        for (const resource of [Resource].flat()) {
          lines.push(`${Effect} ${action} on ${short(resource)}`);
        }
      }
      if (more.NotAction || more.NotResource || more.Condition) {
        lines.push(`unexpected: ${JSON.stringify(more)}`);
      }
    }
  }
  return lines.sort();
}

/** Runs the code of a CloudFront function, exactly as it is in the template. */
export function cloudFrontFunction(resource) {
  return new Function(`${resource.Properties.FunctionCode}\nreturn handler;`)();
}
