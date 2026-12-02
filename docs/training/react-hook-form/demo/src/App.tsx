import { BidForm } from './BidForm';
import { LoginForm } from './LoginForm';

export function App() {
  return (
    <main className="page">
      <h1>React Hook Form demo</h1>
      <p className="muted">
        Two forms from the Live Auctions app (GPW-12). Each form shows how many times it has rendered: type in a field
        and the number does not change, because React Hook Form reads the inputs without storing every keystroke in
        React state.
      </p>
      <div className="grid">
        <BidForm />
        <LoginForm />
      </div>
    </main>
  );
}
