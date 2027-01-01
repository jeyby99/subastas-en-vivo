/** What the form would send. An <output> is announced by screen readers when it changes. */
export function Sent({ data }: { data: string }) {
  return (
    <output className="sent">{data}</output>
  );
}
