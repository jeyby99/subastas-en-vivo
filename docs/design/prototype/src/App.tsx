import { Shell } from './components/Shell';
import { useRoute } from './router';
import { AuctionList } from './screens/AuctionList';
import { AuctionRoom } from './screens/AuctionRoom';
import { Login } from './screens/Login';
import { Sell } from './screens/Sell';
import { SignUp } from './screens/SignUp';

export function App() {
  const route = useRoute();

  return (
    <Shell route={route}>
      {route.name === 'login' && <Login />}
      {route.name === 'signup' && <SignUp />}
      {route.name === 'auctions' && <AuctionList />}
      {route.name === 'auction' && <AuctionRoom key={route.id} id={route.id} />}
      {route.name === 'sell' && <Sell />}
    </Shell>
  );
}
