// Profile, devices, logs, streak, wallet, pets, friends, nudges, payment timeline.
// Actions: suspend, unsuspend, reset streak, grant Droplets/pets, temporary premium, force logout, delete.
export default async function UserDetailPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  return <h1 className="text-2xl font-semibold">User {id}</h1>;
}
