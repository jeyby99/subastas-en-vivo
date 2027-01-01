import { useQueryClient } from '@tanstack/react-query';
import { useRef, useState, type ChangeEvent } from 'react';
import { useForm } from 'react-hook-form';
import { Link, Navigate, useNavigate, useParams } from 'react-router';
import { api, isApiError, isDemo, type Auction, type Category, type ItemSuggestion, type NewAuction } from '../api';
import { AuctionCard } from '../components/AuctionCard';
import { Icon } from '../components/Icon';
import { SuggestText } from '../components/SuggestText';
import { categories, formatPrice } from '../lib/format';
import { shrinkPhoto, type ShrunkPhoto } from '../lib/image';
import { publishKey } from '../lib/publishKey';
import { keys, useAuction, useNow } from '../lib/queries';
import { useSession } from '../lib/session';
import { useSubmitOnce } from '../lib/submitOnce';

interface SellForm {
  title: string;
  category: Category;
  description: string;
  startingPrice: number;
  closesAt: string;
}

function localInputValue(date: Date): string {
  const offset = date.getTimezoneOffset() * 60_000;
  return new Date(date.getTime() - offset).toISOString().slice(0, 16);
}

/** Organisms / Publish Form, with the buyer preview from the Figma seller flow. */
export function Sell() {
  const { user, token, ready } = useSession();
  const navigate = useNavigate();
  const client = useQueryClient();
  const now = useNow(30_000);
  const [error, setError] = useState<string | null>(null);
  const [photo, setPhoto] = useState<ShrunkPhoto | null>(null);
  const [preparing, setPreparing] = useState(false);
  const lastChoice = useRef(0);
  // GPW-229: a retry with the same data sends the same key, so an auction saved by an earlier try comes back.
  const [key] = useState(publishKey);
  const { register, handleSubmit, watch, getValues, setValue, formState } = useForm<SellForm>({
    defaultValues: {
      title: '',
      category: 'MUSIC',
      description: '',
      startingPrice: 80,
      closesAt: localInputValue(new Date(Date.now() + 2 * 60 * 60_000)),
    },
  });
  const errors = formState.errors;
  // GPW-152: what the AI wrote. A field with any other text belongs to the seller, so a suggestion never replaces it.
  const [suggested, setSuggested] = useState<ItemSuggestion>({ title: '', description: '' });
  const canFill = (field: keyof ItemSuggestion, text: string) => !text.trim() || text === suggested[field];
  const fillWith = (suggestion: ItemSuggestion) => {
    const free = (['title', 'description'] as const).filter((field) => canFill(field, getValues(field)));
    for (const field of free) setValue(field, suggestion[field], { shouldDirty: true, shouldValidate: true });
    setSuggested((before) => ({ ...before, ...Object.fromEntries(free.map((field) => [field, suggestion[field]])) }));
    return free.length > 0;
  };
  const publish = useSubmitOnce({
    mutationFn: (input: NewAuction) => api.createAuction(token!, input, key.keyFor(input)),
    onMutate: () => setError(null),
    onSuccess: (auction) => {
      key.succeeded();
      void client.invalidateQueries({ queryKey: keys.auctions });
      navigate(`/vender/publicada/${auction.id}`);
    },
    onError: (caught) => {
      key.failed(caught);
      setError(isApiError(caught) ? caught.message : 'No pudimos publicar el artículo.');
    },
  });
  const wrongFields = Object.keys(errors).length;

  if (ready && !user) return <Navigate to="/ingresar" state={{ from: '/vender' }} replace />;

  const values = watch();
  const preview: Auction = {
    id: 'preview',
    sellerId: user?.id ?? '',
    sellerName: user?.displayName ?? '',
    sellerCity: user?.city ?? '',
    title: values.title || 'Título del artículo',
    description: values.description,
    category: values.category,
    imageUrl: photo?.url ?? null,
    startingPrice: Number(values.startingPrice) || 0,
    currentPrice: Number(values.startingPrice) || 0,
    minimumRaise: 5,
    bidCount: 0,
    watchers: 0,
    status: 'OPEN',
    closesAt: values.closesAt ? new Date(values.closesAt).toISOString() : new Date(now + 3_600_000).toISOString(),
    leaderId: null,
    winnerBidId: null,
    outcome: 'PENDING',
    winner: null,
    finalPrice: null,
    version: 0,
    createdAt: new Date(now).toISOString(),
  };

  const choosePhoto = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = ''; // so the same file can be chosen again after an error
    if (!file) return;
    const choice = ++lastChoice.current;
    setError(null);
    setPreparing(true);
    try {
      const result = await shrinkPhoto(file);
      if (choice === lastChoice.current) setPhoto(result);
    } catch {
      if (choice === lastChoice.current) setError('No pudimos leer esa imagen. Prueba con otra foto.');
    } finally {
      if (choice === lastChoice.current) setPreparing(false);
    }
  };

  const submit = handleSubmit((form) =>
    publish.submit({
      title: form.title,
      description: form.description,
      category: form.category,
      startingPrice: Number(form.startingPrice),
      closesAt: new Date(form.closesAt).toISOString(),
      imageUrl: photo?.url ?? null,
    }),
  );

  return (
    <>
      <Link className="back wide-only" to="/subastas">
        <Icon name="arrowLeft" size={16} /> Cancelar
      </Link>
      <div className="sell">
        <section className="panel">
          <h1>Publicar un artículo</h1>
          <p className="muted">Define un precio inicial y la hora de cierre. Los compradores pujan en vivo hasta el cierre.</p>
          <form className="form" onSubmit={submit} noValidate>
            {wrongFields > 0 && (
              <p className="toast error phone-only" role="alert">
                <Icon name="info" />
                Revisa {wrongFields} {wrongFields === 1 ? 'campo' : 'campos'} antes de publicar.
              </p>
            )}
            {error && (
              <p className="toast error" role="alert">
                <span className="phone-only">
                  <Icon name="info" />
                </span>
                {error}
              </p>
            )}
            <label className={photo ? 'upload has-photo' : 'upload'}>
              <input
                className="sr-only"
                type="file"
                accept="image/*"
                onChange={(event) => void choosePhoto(event)}
              />
              {photo ? (
                <>
                  <img src={photo.url} alt="Foto elegida" data-engine={photo.engine} />
                  <div>
                    {!preparing && <strong className="phone-only">Foto lista</strong>}
                    <span>{preparing ? 'Preparando la foto…' : 'Cambiar foto'}</span>
                  </div>
                </>
              ) : (
                <>
                  <div className="wide-only">
                    <Icon name="plus" />
                  </div>
                  <div className="phone-only">
                    <Icon name="camera" size={28} />
                  </div>
                  {preparing ? 'Preparando la foto…' : 'Agregar foto'}
                  <span className="hint">JPG o PNG.{isDemo && ' En el prototipo se guarda solo en este navegador.'}</span>
                </>
              )}
            </label>
            {photo && !isDemo && (
              <p className="photo-notice" role="status">
                <Icon name="info" />
                Es solo una vista previa: los compradores todavía no verán esta foto.
              </p>
            )}
            <SuggestText
              token={token}
              photo={preparing ? null : (photo?.url ?? null)}
              canFill={canFill('title', values.title) || canFill('description', values.description)}
              fill={fillWith}
            />
            <label className="field">
              Título
              <input
                placeholder="Ej.: Guitarra acústica"
                aria-invalid={!!errors.title}
                {...register('title', { required: 'Escribe un título.', minLength: { value: 3, message: 'Mínimo 3 caracteres.' } })}
              />
              {errors.title && <span className="field-error">{errors.title.message}</span>}
            </label>
            <label className="field">
              Categoría
              <select {...register('category')}>
                {categories.map((category) => (
                  <option key={category.value} value={category.value}>
                    {category.label}
                  </option>
                ))}
              </select>
            </label>
            <label className="field">
              Descripción
              <textarea rows={3} placeholder="Estado, accesorios y detalles importantes" {...register('description')} />
            </label>
            <div className="form-row">
              <label className="field">
                Precio inicial (USD)
                <input
                  type="number"
                  min={1}
                  step={1}
                  aria-invalid={!!errors.startingPrice}
                  {...register('startingPrice', {
                    valueAsNumber: true,
                    min: { value: 1, message: 'Mínimo $1.' },
                    required: 'Ingresa un precio.',
                  })}
                />
                {errors.startingPrice && <span className="field-error">{errors.startingPrice.message}</span>}
              </label>
              <label className="field">
                Hora de cierre
                <input
                  type="datetime-local"
                  aria-invalid={!!errors.closesAt}
                  {...register('closesAt', {
                    required: 'Elige la hora de cierre.',
                    validate: (value) =>
                      new Date(value).getTime() > Date.now() + 60_000 || 'El cierre debe ser en el futuro.',
                  })}
                />
                {errors.closesAt && <span className="field-error">{errors.closesAt.message}</span>}
              </label>
            </div>
            <p className="hint">
              Cada puja suma al menos $5. El servidor cierra la subasta a la hora indicada.
              <span className="phone-only"> El precio no puede cambiar después de la primera puja.</span>
            </p>
            <div className="form-actions">
              <button className="btn btn-primary btn-block" type="submit" disabled={publish.isPending || preparing}>
                {publish.isPending ? 'Publicando…' : 'Publicar artículo'}
              </button>
            </div>
          </form>
        </section>

        <aside className="preview wide-only" aria-label="Vista previa para compradores">
          <h2 className="label">Vista del comprador</h2>
          <div inert>
            <AuctionCard auction={preview} now={now} />
          </div>
          <p className="info-note">
            <Icon name="info" />
            La subasta se cierra sola a la hora que elijas. El precio no puede cambiar después de la primera puja.
          </p>
        </aside>
      </div>
    </>
  );
}

export function SellSuccess() {
  const { id = '' } = useParams();
  const { data: auction, isPending, error, refetch } = useAuction(id);
  const now = useNow();
  if (isPending) return <p className="muted page-loading">Cargando…</p>;
  if (!auction) {
    return isApiError(error) && error.code === 'NOT_FOUND' ? (
      <div className="empty">
        <p>Esta subasta no existe.</p>
        <Link to="/subastas">Volver a las subastas</Link>
      </div>
    ) : (
      <div className="empty" role="alert">
        <p>No pudimos cargar la subasta. Si la acabas de publicar, ya está guardada.</p>
        <button className="btn btn-secondary" type="button" onClick={() => void refetch()}>
          Reintentar
        </button>
      </div>
    );
  }
  return (
    <section className="success">
      <div className="success-icon">
        <Icon name="check" size={28} />
      </div>
      <h1>¡Tu subasta está en vivo!</h1>
      <p className="muted">
        {auction.title} recibe pujas hasta el {new Date(auction.closesAt).toLocaleString('es-EC', { dateStyle: 'medium', timeStyle: 'short' })}.
        Precio inicial {formatPrice(auction.startingPrice)}.
      </p>
      <AuctionCard auction={auction} now={now} />
      <Link className="btn btn-primary btn-block" to={`/subastas/${auction.id}`}>
        Ver subasta
      </Link>
      <Link className="btn btn-secondary btn-block" to="/vender">
        Publicar otro artículo
      </Link>
    </section>
  );
}
