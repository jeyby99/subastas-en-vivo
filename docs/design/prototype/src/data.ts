// Sample data for the prototype. Interface text is in Spanish for Ecuadorian users.

export interface Bid {
  bidder: string;
  amount: number;
  minutesAgo: number;
}

export interface Auction {
  id: number;
  title: string;
  category: string;
  seller: string;
  condition: string;
  description: string;
  currentPrice: number;
  endsInMinutes: number;
  history: Bid[];
}

export const MIN_INCREMENT = 5;

export const categories = ['Todas', 'Electrónica', 'Música', 'Deportes', 'Hogar'];

export const auctions: Auction[] = [
  {
    id: 1,
    title: 'Cámara de rollo vintage',
    category: 'Electrónica',
    seller: 'Andrea M.',
    condition: 'Usado, buen estado',
    description: 'Cámara de 35 mm con lente fijo y estuche original. Probada con un rollo nuevo.',
    currentPrice: 100,
    endsInMinutes: 12,
    history: [
      { bidder: 'Carlos R.', amount: 100, minutesAgo: 2 },
      { bidder: 'Lucía P.', amount: 95, minutesAgo: 6 },
      { bidder: 'Carlos R.', amount: 90, minutesAgo: 11 },
    ],
  },
  {
    id: 2,
    title: 'Guitarra acústica',
    category: 'Música',
    seller: 'Diego V.',
    condition: 'Como nueva',
    description: 'Guitarra de cuerdas de acero con tapa de abeto sólido. Incluye funda.',
    currentPrice: 240,
    endsInMinutes: 45,
    history: [
      { bidder: 'María S.', amount: 240, minutesAgo: 4 },
      { bidder: 'Jorge T.', amount: 230, minutesAgo: 9 },
    ],
  },
  {
    id: 3,
    title: 'Bicicleta de montaña',
    category: 'Deportes',
    seller: 'Pablo G.',
    condition: 'Usado',
    description: 'Aro 29, frenos de disco, 21 velocidades. Mantenimiento reciente.',
    currentPrice: 410,
    endsInMinutes: 90,
    history: [{ bidder: 'Ana L.', amount: 410, minutesAgo: 15 }],
  },
  {
    id: 4,
    title: 'Cafetera espresso',
    category: 'Hogar',
    seller: 'Sofía C.',
    condition: 'Nueva, en caja',
    description: 'Cafetera de 15 bares con vaporizador de leche. Sin abrir.',
    currentPrice: 85,
    endsInMinutes: 5,
    history: [
      { bidder: 'Luis F.', amount: 85, minutesAgo: 1 },
      { bidder: 'Paola N.', amount: 80, minutesAgo: 3 },
    ],
  },
];

export const findAuction = (id: number) => auctions.find((auction) => auction.id === id);

export function formatTimeLeft(minutes: number): string {
  if (minutes <= 0) return 'Cerrada';
  if (minutes < 60) return `Termina en ${minutes} min`;
  const hours = Math.floor(minutes / 60);
  return `Termina en ${hours} h ${minutes % 60} min`;
}
