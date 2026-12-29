import type { ReactNode } from 'react';
import { Link } from 'react-router';
import type { PendingPayment } from '../api';
import { formatPrice } from '../lib/format';
import { formatDeadline, toPay, totalOf } from '../lib/pendingPayments';
import { Icon, type IconName } from './Icon';

const ICONS: Record<'danger' | 'accent' | 'success', IconName> = { danger: 'info', accent: 'clock', success: 'check' };

/** App / Payment Notice (GPW-206). The title says the state in words: the color only repeats it. */
export function PaymentNotice({ tone, title, children }: { tone: keyof typeof ICONS; title: string; children: ReactNode }) {
  return (
    <div className={`pay-notice tone-${tone}`}>
      <Icon name={ICONS[tone]} size={22} />
      <div>
        <p className="pay-notice-title">{title}</p>
        {children}
      </div>
    </div>
  );
}

const name = ({ title }: PendingPayment) => `«${title}»`;

/** What the user owes, in "Mi cuenta". One button for all: a new card pays every declined purchase. */
export function OwedNotice({ owed }: { owed: PendingPayment[] }) {
  const due = toPay(owed);
  const charging = owed.filter((purchase) => purchase.paymentStatus === 'PENDING');
  const [first] = due;
  const total = formatPrice(totalOf(due));
  return (
    <section className="pay-notices" aria-label="Pagos pendientes">
      {first && (
        <PaymentNotice tone="danger" title={due.length === 1 ? `No pudimos cobrar ${total}` : `No pudimos cobrar ${due.length} compras`}>
          {due.length === 1 ? (
            <p>
              Paga {name(first)} antes del {formatDeadline(first.deadline)}. No hay penalización.
            </p>
          ) : (
            <>
              <ul>
                {due.map((purchase) => (
                  <li key={purchase.auctionId}>
                    {purchase.title}, {formatPrice(purchase.amount)}: hasta el {formatDeadline(purchase.deadline)}
                  </li>
                ))}
              </ul>
              <p>No hay penalización.</p>
            </>
          )}
          <Link className="btn btn-primary btn-block" to="/cuenta/tarjeta">
            Cambiar tarjeta y pagar{due.length > 1 && ` ${total}`}
          </Link>
        </PaymentNotice>
      )}
      {charging.length > 0 && (
        <PaymentNotice tone="accent" title={`Estamos cobrando ${formatPrice(totalOf(charging))}`}>
          <p>{charging.map(name).join(', ')}. Te mostraremos aquí el resultado.</p>
        </PaymentNotice>
      )}
    </section>
  );
}

/** What the new card pays, before the button that saves it. */
export function PurchasesToPay({ owed }: { owed: PendingPayment[] }) {
  const due = toPay(owed);
  const charging = owed.filter((purchase) => purchase.paymentStatus === 'PENDING');
  return (
    <section className="to-pay" aria-label="Lo que se va a cobrar">
      {due.length > 0 && (
        <>
          <h2>Se cobrará ahora en esta tarjeta</h2>
          <ul>
            {due.map((purchase) => (
              <li key={purchase.auctionId}>
                <span>
                  <strong>{purchase.title}</strong>
                  <span className="muted">Hasta el {formatDeadline(purchase.deadline)}</span>
                </span>
                <strong>{formatPrice(purchase.amount)}</strong>
              </li>
            ))}
          </ul>
          {due.length > 1 && (
            <p className="to-pay-total">
              <span>Total</span> <span>{formatPrice(totalOf(due))}</span>
            </p>
          )}
        </>
      )}
      {charging.map((purchase) => (
        <p className="muted" key={purchase.auctionId}>
          El cobro de {formatPrice(purchase.amount)} por {name(purchase)} ya está en curso
          {due.length > 0 && ' y no está en el total'}. Si lo rechazan, se cobrará en la tarjeta nueva.
        </p>
      ))}
    </section>
  );
}
