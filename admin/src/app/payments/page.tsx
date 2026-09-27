import { Planned } from '@/components/planned';

export default function PaymentsPage() {
  return (
    <Planned title="Payments" phase="v1.2 (Premium)">
      <p>Subscriptions and their state (active, grace, on hold, canceled, expired), revenue by plan, refunds and chargebacks.</p>
      <p>Refunds are issued in the Play Console; this page will mirror their state.</p>
    </Planned>
  );
}
