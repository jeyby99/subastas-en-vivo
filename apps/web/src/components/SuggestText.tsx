import { useEffect, useRef, useState } from 'react';
import { api, isApiError, isDemo, type ItemSuggestion } from '../api';
import { jpegToSend } from '../lib/image';
import { useSubmitOnce } from '../lib/submitOnce';
import { Icon } from './Icon';

interface Props {
  token: string | null;
  /** `data:` address of the photo of the form, or null without one. */
  photo: string | null;
  /** False when the seller already wrote both fields, so there is nothing to ask. */
  canFill: boolean;
  /** Fills the empty fields and says whether it changed any. */
  fill(suggestion: ItemSuggestion): boolean;
}

/** Molecules / Suggest Text: a first title and description from the photo (GPW-152). Publishing never waits for it. */
export function SuggestText({ token, photo, canFill, fill }: Props) {
  const [note, setNote] = useState<{ role: 'status' | 'alert'; text: string } | null>(null);
  const currentPhoto = useRef(photo);
  useEffect(() => {
    currentPhoto.current = photo;
  }, [photo]);

  const suggest = useSubmitOnce({
    mutationFn: async (url: string) => ({ url, suggestion: await api.suggestText(token!, await jpegToSend(url)) }),
    onMutate: () => setNote(null),
    onSuccess: ({ url, suggestion }) => {
      if (url !== currentPhoto.current) return; // it describes another photo
      setNote({
        role: 'status',
        text: fill(suggestion)
          ? 'La IA escribió este texto a partir de la foto y puede equivocarse. Revísalo antes de publicar.'
          : 'No cambiamos nada: ya habías escrito el título y la descripción.',
      });
    },
    onError: (caught) => {
      const reason = isApiError(caught) && caught.code !== 'VALIDATION_ERROR' ? caught.message : 'No pudimos sugerir un texto.';
      setNote({ role: 'alert', text: `${reason} Puedes escribir el texto y publicar igual.` });
    },
  });

  return (
    <div className="suggestion">
      <button
        className="btn btn-secondary"
        type="button"
        aria-describedby="suggestion-notice"
        disabled={!photo || !canFill || suggest.isPending}
        onClick={() => photo && suggest.submit(photo)}
      >
        {suggest.isPending ? 'Mirando la foto…' : 'Sugerir con IA'}
      </button>
      <p className="hint" id="suggestion-notice">
        {!canFill && 'Deja vacío el título o la descripción para pedir una sugerencia. '}
        {isDemo
          ? 'En el prototipo la foto no se envía: el texto es un ejemplo.'
          : 'La foto se envía a Google, que puede usarla para mejorar sus productos. No uses fotos con personas.'}
      </p>
      {note && (
        <p className={note.role === 'alert' ? 'toast error' : 'info-note'} role={note.role}>
          {note.role === 'status' && <Icon name="info" />}
          {note.text}
        </p>
      )}
    </div>
  );
}
