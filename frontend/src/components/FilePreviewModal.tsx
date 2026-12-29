import { useEffect, useState } from 'react';
import { Download, Loader2, ShieldCheck, X } from 'lucide-react';
import { api, CloudVaultApiError } from '../api/client';
import type { FileItem } from '../types/cloudvault';
import { formatBytes, providerLabel } from '../utils/format';
import { BlockedOperationBanner } from './BlockedOperationBanner';

export function FilePreviewModal({
  file,
  onClose,
}: {
  file: FileItem | null;
  onClose: () => void;
}) {
  const [objectUrl, setObjectUrl] = useState<string | null>(null);
  const [textContent, setTextContent] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<CloudVaultApiError | Error | null>(null);

  useEffect(() => {
    if (!file) return;
    let active = true;
    let createdUrl: string | null = null;
    setLoading(true);
    setError(null);
    setObjectUrl(null);
    setTextContent(null);

    api
      .fetchFileBlob(file.id, true)
      .then(async (blob) => {
        if (!active) return;
        if (file.contentType.startsWith('text/')) {
          setTextContent(await blob.text());
        } else {
          createdUrl = URL.createObjectURL(blob);
          setObjectUrl(createdUrl);
        }
      })
      .catch((err) => {
        if (active) setError(err as CloudVaultApiError | Error);
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
      if (createdUrl) URL.revokeObjectURL(createdUrl);
    };
  }, [file]);

  if (!file) return null;

  const isImage = file.contentType.startsWith('image/');
  const isPdf = file.contentType === 'application/pdf';
  const isVideo = file.contentType.startsWith('video/');

  const handleDownload = async () => {
    try {
      const blob = await api.fetchFileBlob(file.id, false);
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = file.fileName;
      a.click();
      URL.revokeObjectURL(url);
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
    }
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/80 p-4 backdrop-blur-sm">
      <div className="cv-card flex max-h-[90vh] w-full max-w-4xl flex-col overflow-hidden">
        <div className="flex items-center justify-between border-b border-slate-200 px-5 py-4 dark:border-indigo-500/20">
          <div>
            <h3 className="text-base font-semibold text-slate-900 dark:text-white">{file.fileName}</h3>
            <p className="mt-0.5 flex items-center gap-2 text-xs text-slate-500 dark:text-slate-400">
              <span>{providerLabel(file.provider)}</span>
              <span>•</span>
              <span>{formatBytes(file.fileSize)}</span>
              <span>•</span>
              <span className="inline-flex items-center gap-1 text-cyan-500">
                <ShieldCheck className="h-3.5 w-3.5" /> Authenticated &amp; bandwidth-metered
              </span>
            </p>
          </div>
          <div className="flex items-center gap-2">
            <button
              onClick={handleDownload}
              className="inline-flex items-center gap-1.5 rounded-xl bg-indigo-600 px-3 py-1.5 text-xs font-medium text-white hover:bg-indigo-500"
            >
              <Download className="h-3.5 w-3.5" /> Download
            </button>
            <button
              onClick={onClose}
              aria-label="Close preview"
              className="rounded-xl p-1.5 text-slate-400 hover:bg-slate-200 dark:hover:bg-navy-800"
            >
              <X className="h-5 w-5" />
            </button>
          </div>
        </div>

        <div className="flex-1 overflow-auto bg-slate-100 p-6 dark:bg-navy-950">
          {error && <BlockedOperationBanner error={error} />}
          {loading && (
            <div className="flex h-64 items-center justify-center gap-2 text-slate-400">
              <Loader2 className="h-5 w-5 animate-spin" /> Checking bandwidth allowance &amp; streaming preview...
            </div>
          )}
          {!loading && !error && isImage && objectUrl && (
            <img src={objectUrl} alt={file.fileName} className="mx-auto max-h-[65vh] rounded-xl object-contain" />
          )}
          {!loading && !error && isPdf && objectUrl && (
            <iframe title={file.fileName} src={objectUrl} className="h-[68vh] w-full rounded-xl border-0" />
          )}
          {!loading && !error && isVideo && objectUrl && (
            <video controls src={objectUrl} className="mx-auto max-h-[65vh] w-full rounded-xl bg-black" />
          )}
          {!loading && !error && textContent !== null && (
            <pre className="whitespace-pre-wrap rounded-xl bg-white p-4 font-mono text-xs text-slate-800 dark:bg-navy-900 dark:text-slate-200">
              {textContent}
            </pre>
          )}
          {!loading && !error && !isImage && !isPdf && !isVideo && textContent === null && (
            <div className="py-16 text-center text-sm text-slate-400">
              Inline preview is not available for <span className="font-mono">{file.contentType}</span>. Use Download above.
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
