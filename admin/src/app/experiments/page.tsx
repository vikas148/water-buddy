import { Planned } from '@/components/planned';

export default function ExperimentsPage() {
  return (
    <Planned title="Experiments" phase="v1.2 (with the paywall)">
      <p>A/B tests for reminder copy, paywall price and onboarding, with the winning metric for each group.</p>
      <p>Until then, try a change on a share of users with a flag in Feature launches.</p>
    </Planned>
  );
}
