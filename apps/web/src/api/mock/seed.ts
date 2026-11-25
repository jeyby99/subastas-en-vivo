// Sample data that matches the Figma prototype (GPW-50): same items, prices and bidders.
// Closing times are relative to the moment the demo starts, so every presentation begins fresh.

import type { Auction, Bid, Category } from '../types';
import type { State, StoredUser } from './engine';

const MINUTE = 60_000;

/** Demo accounts. They exist only in the browser of whoever runs the prototype. */
export const DEMO_PASSWORD = 'demo1234';
export const DEMO_BUYER_EMAIL = 'comprador@demo.ec';
export const DEMO_SELLER_EMAIL = 'vendedora@demo.ec';

interface SeedAuction {
  title: string;
  category: Category;
  image: string;
  description: string;
  startingPrice: number;
  closesInMinutes: number;
  watchers: number;
  seller: string;
  history: Array<[bidder: string, amount: number, minutesAgo: number]>;
}

const sellers: Record<string, { name: string; city: string }> = {
  'seller-ana': { name: 'Ana M.', city: 'Quito' },
  'seller-diego': { name: 'Diego V.', city: 'Guayaquil' },
  'seller-sofia': { name: 'Sofía C.', city: 'Cuenca' },
};

const rivals: Record<string, string> = {
  'rival-carlos': 'Carlos R.',
  'rival-lucia': 'Lucía P.',
  'rival-maria': 'María S.',
};

const items: Array<SeedAuction> = [
  {
    title: 'Cámara de rollo vintage',
    image: 'camera-vintage',
    category: 'CAMERAS',
    description:
      'Telemétrica de 35 mm de 1978. Probada con un rollo nuevo: obturador, fotómetro y lente funcionan. Incluye el estuche de cuero original.',
    startingPrice: 60,
    closesInMinutes: 5,
    watchers: 23,
    seller: 'seller-ana',
    history: [
      ['rival-carlos', 90, 11],
      ['rival-lucia', 95, 6],
      ['rival-carlos', 100, 2],
    ],
  },
  {
    title: 'Guitarra acústica',
    image: 'guitar',
    category: 'MUSIC',
    description: 'Cuerdas de acero y tapa sólida de abeto. Incluye funda acolchada.',
    startingPrice: 80,
    closesInMinutes: 6 * 24 * 60 + 120,
    watchers: 12,
    seller: 'seller-diego',
    history: [],
  },
  {
    title: 'Bicicleta urbana',
    image: 'city-bike',
    category: 'BIKES',
    description: 'Aro 28, cambios Shimano de 7 velocidades y canasta delantera. Mantenimiento reciente.',
    startingPrice: 180,
    closesInMinutes: 100,
    watchers: 18,
    seller: 'seller-sofia',
    history: [
      ['rival-maria', 230, 20],
      ['rival-lucia', 235, 12],
      ['rival-maria', 240, 4],
    ],
  },
  {
    title: 'Cafetera espresso',
    image: 'espresso',
    category: 'HOME',
    description: 'Bomba de 15 bares con vaporizador de leche. Nueva, en su caja sellada.',
    startingPrice: 120,
    closesInMinutes: 185,
    watchers: 9,
    seller: 'seller-ana',
    history: [
      ['rival-carlos', 140, 30],
      ['rival-maria', 145, 18],
      ['rival-lucia', 150, 7],
    ],
  },
  {
    title: 'Cámara instantánea',
    image: 'camera-instant',
    category: 'CAMERAS',
    description: 'Imprime fotos al instante. Incluye dos paquetes de película.',
    startingPrice: 35,
    closesInMinutes: 330,
    watchers: 7,
    seller: 'seller-diego',
    history: [
      ['rival-lucia', 40, 25],
      ['rival-carlos', 45, 9],
    ],
  },
  {
    title: 'Tocadiscos de vinilo',
    image: 'turntable',
    category: 'MUSIC',
    description: 'Tracción por correa, tres velocidades y parlantes integrados.',
    startingPrice: 100,
    closesInMinutes: 550,
    watchers: 15,
    seller: 'seller-sofia',
    history: [
      ['rival-maria', 110, 40],
      ['rival-carlos', 115, 22],
      ['rival-maria', 120, 3],
    ],
  },
  {
    title: 'Casco de ciclismo de ruta',
    image: 'helmet',
    category: 'BIKES',
    description: 'Talla M, certificado, con luz trasera recargable.',
    startingPrice: 30,
    closesInMinutes: 28 * 60,
    watchers: 4,
    seller: 'seller-diego',
    history: [['rival-lucia', 35, 50]],
  },
  {
    title: 'Juego de tazas de cerámica',
    image: 'mugs',
    category: 'HOME',
    description: 'Seis tazas hechas a mano en Cuenca. Aptas para microondas.',
    startingPrice: 20,
    closesInMinutes: 49 * 60,
    watchers: 6,
    seller: 'seller-sofia',
    history: [['rival-carlos', 25, 35]],
  },
];

export async function hashPassword(password: string): Promise<string> {
  const data = new TextEncoder().encode(`live-auctions-demo:${password}`);
  const digest = await crypto.subtle.digest('SHA-256', data);
  return Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, '0')).join('');
}

export async function createSeed(now: number): Promise<State> {
  const passwordHash = await hashPassword(DEMO_PASSWORD);
  const users: StoredUser[] = [
    {
      id: 'user-demo-buyer',
      email: DEMO_BUYER_EMAIL,
      displayName: 'Jhon A.',
      city: 'Quito',
      roles: ['BUYER', 'SELLER'],
      cardVerified: true,
      passwordHash,
    },
    {
      id: 'seller-ana',
      email: DEMO_SELLER_EMAIL,
      displayName: sellers['seller-ana'].name,
      city: sellers['seller-ana'].city,
      roles: ['BUYER', 'SELLER'],
      cardVerified: true,
      passwordHash,
    },
    ...Object.entries(sellers)
      .filter(([id]) => id !== 'seller-ana')
      .map(([id, seller]) => ({
        id,
        email: `${id}@demo.ec`,
        displayName: seller.name,
        city: seller.city,
        roles: ['BUYER', 'SELLER'] as StoredUser['roles'],
        cardVerified: true,
        passwordHash,
      })),
    ...Object.entries(rivals).map(([id, name]) => ({
      id,
      email: `${id}@demo.ec`,
      displayName: name,
      city: 'Quito',
      roles: ['BUYER'] as StoredUser['roles'],
      cardVerified: true,
      passwordHash,
    })),
  ];

  const auctions: Auction[] = [];
  const bids: Bid[] = [];
  items.forEach((item, index) => {
    const id = `auc-${index + 1}`;
    const seller = sellers[item.seller];
    item.history.forEach(([bidderId, amount, minutesAgo], position) => {
      bids.push({
        id: `${id}-bid-${position + 1}`,
        auctionId: id,
        bidderId,
        bidderName: rivals[bidderId],
        amount,
        status: position === item.history.length - 1 ? 'ACCEPTED' : 'OUTBID',
        idempotencyKey: `seed-${id}-${position}`,
        createdAt: new Date(now - minutesAgo * MINUTE).toISOString(),
      });
    });
    const last = item.history.at(-1);
    auctions.push({
      id,
      sellerId: item.seller,
      sellerName: seller.name,
      sellerCity: seller.city,
      title: item.title,
      description: item.description,
      category: item.category,
      imageUrl: `/images/auctions/${item.image}.jpg`,
      startingPrice: item.startingPrice,
      currentPrice: last ? last[1] : item.startingPrice,
      minimumRaise: 5,
      bidCount: item.history.length,
      watchers: item.watchers,
      status: 'OPEN',
      closesAt: new Date(now + item.closesInMinutes * MINUTE).toISOString(),
      leaderId: last ? last[0] : null,
      winnerBidId: null,
      version: item.history.length + 1,
      createdAt: new Date(now - 3 * 60 * MINUTE).toISOString(),
    });
  });

  return { users, auctions, bids, sequence: 100 };
}
