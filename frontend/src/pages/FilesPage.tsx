import { useEffect, useRef, useState } from 'react';
import {
  ArrowRightLeft,
  CheckSquare,
  ChevronRight,
  Download,
  Eye,
  File as FileIcon,
  Folder,
  FolderPlus,
  Grid3X3,
  List as ListIcon,
  Pencil,
  RotateCcw,
  Search,
  Star,
  Trash2,
  Upload,
  X,
} from 'lucide-react';
import { api, CloudVaultApiError } from '../api/client';
import type { FileItem, FolderItem, StorageConnection } from '../types/cloudvault';
import { formatBytes, formatDate, providerShortBadge } from '../utils/format';
import { BlockedOperationBanner } from '../components/BlockedOperationBanner';
import { FilePreviewModal } from '../components/FilePreviewModal';

export type FilesViewMode = 'all' | 'recent' | 'starred' | 'trash';

export function FilesPage({
  viewMode,
  connections,
  onDataChanged,
}: {
  viewMode: FilesViewMode;
  connections: StorageConnection[];
  onDataChanged: () => Promise<void>;
}) {
  const [selectedConnectionId, setSelectedConnectionId] = useState<string>('');
  const [currentFolderId, setCurrentFolderId] = useState<string | null>(null);
  const [breadcrumbs, setBreadcrumbs] = useState<FolderItem[]>([]);
  const [folders, setFolders] = useState<FolderItem[]>([]);
  const [files, setFiles] = useState<FileItem[]>([]);
  const [layout, setLayout] = useState<'grid' | 'list'>('list');
  const [search, setSearch] = useState('');
  const [sortBy, setSortBy] = useState<'name' | 'size' | 'modified'>('name');
  const [sortDir, setSortDir] = useState<'asc' | 'desc'>('asc');
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());

  const [uploadTargetConnId, setUploadTargetConnId] = useState<string>('');
  const [uploadProgress, setUploadProgress] = useState<number | null>(null);
  const [dragging, setDragging] = useState(false);
  const uploadAbortRef = useRef<AbortController | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const [newFolderName, setNewFolderName] = useState('');
  const [showNewFolder, setShowNewFolder] = useState(false);
  const [previewFile, setPreviewFile] = useState<FileItem | null>(null);
  const [renamingFile, setRenamingFile] = useState<FileItem | null>(null);
  const [renameValue, setRenameValue] = useState('');
  const [copyMoveTarget, setCopyMoveTarget] = useState<{ file: FileItem; action: 'copy' | 'move' } | null>(null);
  const [destConnId, setDestConnId] = useState('');
  const [error, setError] = useState<CloudVaultApiError | Error | null>(null);

  useEffect(() => {
    if (!uploadTargetConnId && connections.length > 0) {
      setUploadTargetConnId(connections[0].id);
    }
    if (!destConnId && connections.length > 0) {
      setDestConnId(connections[0].id);
    }
  }, [connections, uploadTargetConnId, destConnId]);

  const loadContent = async () => {
    try {
      const [fileList, folderList] = await Promise.all([
        api.listFiles({
          connectionId: selectedConnectionId || undefined,
          folderId: viewMode === 'all' ? currentFolderId ?? undefined : undefined,
          search: search || undefined,
          starred: viewMode === 'starred',
          trashed: viewMode === 'trash',
          recent: viewMode === 'recent',
          sortBy,
          sortDir,
        }),
        viewMode === 'all' || viewMode === 'trash'
          ? api.listFolders({
              connectionId: selectedConnectionId || undefined,
              parentFolderId: viewMode === 'all' ? currentFolderId ?? undefined : undefined,
              trashed: viewMode === 'trash',
            })
          : Promise.resolve([]),
      ]);
      setFiles(fileList);
      setFolders(folderList);
      if (viewMode === 'all' && currentFolderId) {
        setBreadcrumbs(await api.getBreadcrumbs(currentFolderId));
      } else {
        setBreadcrumbs([]);
      }
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
    }
  };

  useEffect(() => {
    setSelectedIds(new Set());
    loadContent();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [viewMode, selectedConnectionId, currentFolderId, search, sortBy, sortDir]);

  const handleUploadFiles = async (fileList: FileList | File[]) => {
    const arr = Array.from(fileList);
    if (arr.length === 0) return;
    const targetConn = uploadTargetConnId || selectedConnectionId || connections[0]?.id;
    if (!targetConn) {
      setError(new Error('Connect a storage provider before uploading files.'));
      return;
    }
    setError(null);
    setUploadProgress(0);
    const controller = new AbortController();
    uploadAbortRef.current = controller;

    try {
      await api.uploadFilesWithProgress(
        targetConn,
        viewMode === 'all' ? currentFolderId : null,
        arr,
        (pct) => setUploadProgress(pct),
        controller.signal
      );
      await loadContent();
      await onDataChanged();
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
    } finally {
      setUploadProgress(null);
      uploadAbortRef.current = null;
    }
  };

  const handleCreateFolder = async (e: React.FormEvent) => {
    e.preventDefault();
    const targetConn = selectedConnectionId || uploadTargetConnId || connections[0]?.id;
    if (!targetConn) return;
    setError(null);
    try {
      await api.createFolder(targetConn, newFolderName, currentFolderId);
      setNewFolderName('');
      setShowNewFolder(false);
      await loadContent();
      await onDataChanged();
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
    }
  };

  const handleDownload = async (file: FileItem) => {
    setError(null);
    try {
      const blob = await api.fetchFileBlob(file.id, false);
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = file.fileName;
      a.click();
      URL.revokeObjectURL(url);
      await onDataChanged();
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
    }
  };

  const handleRenameSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!renamingFile) return;
    setError(null);
    try {
      await api.renameFile(renamingFile.id, renameValue);
      setRenamingFile(null);
      await loadContent();
      await onDataChanged();
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
    }
  };

  const handleCopyMoveSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!copyMoveTarget || !destConnId) return;
    setError(null);
    try {
      if (copyMoveTarget.action === 'copy') {
        await api.copyFile(copyMoveTarget.file.id, destConnId, null);
      } else {
        await api.moveFile(copyMoveTarget.file.id, destConnId, null);
      }
      setCopyMoveTarget(null);
      await loadContent();
      await onDataChanged();
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
    }
  };

  const handleBulkDelete = async () => {
    if (selectedIds.size === 0) return;
    setError(null);
    try {
      await api.bulkDeleteFiles(Array.from(selectedIds), viewMode === 'trash');
      setSelectedIds(new Set());
      await loadContent();
      await onDataChanged();
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
    }
  };

  const toggleSelect = (id: string) => {
    setSelectedIds((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  };

  const titleMap: Record<FilesViewMode, string> = {
    all: 'My Files',
    recent: 'Recent Files',
    starred: 'Starred Files',
    trash: 'Trash',
  };

  return (
    <div
      className="space-y-5"
      onDragOver={(e) => {
        if (viewMode === 'all') {
          e.preventDefault();
          setDragging(true);
        }
      }}
      onDragLeave={() => setDragging(false)}
      onDrop={(e) => {
        if (viewMode === 'all') {
          e.preventDefault();
          setDragging(false);
          if (e.dataTransfer.files.length > 0) {
            handleUploadFiles(e.dataTransfer.files);
          }
        }
      }}
    >
      {/* Header */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">{titleMap[viewMode]}</h1>
          <p className="text-xs text-slate-500 dark:text-slate-400">
            All uploads, downloads, renames, and previews pass strict backend cost-protection checks.
          </p>
        </div>

        {viewMode === 'all' && (
          <div className="flex flex-wrap items-center gap-2">
            <select
              aria-label="Destination provider for upload"
              value={uploadTargetConnId}
              onChange={(e) => setUploadTargetConnId(e.target.value)}
              className="rounded-xl border border-slate-300 bg-white px-3 py-2 text-xs dark:border-indigo-500/30 dark:bg-navy-900 dark:text-white"
            >
              {connections.length === 0 && <option value="">No connections</option>}
              {connections.map((c) => (
                <option key={c.id} value={c.id}>
                  Upload to: {c.connectionName} ({providerShortBadge(c.provider)})
                </option>
              ))}
            </select>
            <button
              onClick={() => setShowNewFolder((v) => !v)}
              disabled={connections.length === 0}
              className="inline-flex items-center gap-1.5 rounded-xl border border-slate-300 px-3 py-2 text-xs font-medium text-slate-700 hover:bg-slate-100 disabled:opacity-50 dark:border-indigo-500/30 dark:text-slate-200 dark:hover:bg-navy-800"
            >
              <FolderPlus className="h-4 w-4" /> New Folder
            </button>
            <button
              onClick={() => fileInputRef.current?.click()}
              disabled={connections.length === 0}
              className="inline-flex items-center gap-1.5 rounded-xl bg-gradient-to-r from-indigo-600 to-violet-600 px-4 py-2 text-xs font-semibold text-white hover:from-indigo-500 hover:to-violet-500 disabled:opacity-50"
            >
              <Upload className="h-4 w-4" /> Upload Files
            </button>
            <input
              ref={fileInputRef}
              type="file"
              multiple
              className="hidden"
              onChange={(e) => {
                if (e.target.files) handleUploadFiles(e.target.files);
                e.target.value = '';
              }}
            />
          </div>
        )}
      </div>

      {error && <BlockedOperationBanner error={error} onDismiss={() => setError(null)} />}

      {/* Upload Progress */}
      {uploadProgress !== null && (
        <div className="cv-card flex items-center justify-between gap-4 p-4">
          <div className="flex-1">
            <div className="mb-1 flex justify-between text-xs font-medium text-indigo-400">
              <span>Uploading with server-enforced byte limit...</span>
              <span>{uploadProgress}%</span>
            </div>
            <div className="h-2 w-full overflow-hidden rounded-full bg-navy-800">
              <div className="h-full bg-cyan-400 transition-all" style={{ width: `${uploadProgress}%` }} />
            </div>
          </div>
          <button
            onClick={() => uploadAbortRef.current?.abort()}
            className="rounded-lg border border-rose-500/30 px-2.5 py-1 text-xs text-rose-400 hover:bg-rose-500/10"
          >
            Cancel
          </button>
        </div>
      )}

      {/* Drag Overlay */}
      {dragging && (
        <div className="rounded-2xl border-2 border-dashed border-cyan-400 bg-cyan-500/10 p-8 text-center text-sm font-medium text-cyan-300">
          Drop files here to upload to {connections.find((c) => c.id === uploadTargetConnId)?.connectionName ?? 'selected bucket'}
        </div>
      )}

      {/* New Folder Input */}
      {showNewFolder && (
        <form onSubmit={handleCreateFolder} className="cv-card flex items-center gap-3 p-4">
          <input
            required
            value={newFolderName}
            onChange={(e) => setNewFolderName(e.target.value)}
            placeholder="Folder name"
            className="flex-1 rounded-xl border border-slate-300 bg-white px-3 py-2 text-sm dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
          />
          <button type="submit" className="rounded-xl bg-indigo-600 px-4 py-2 text-xs font-semibold text-white">
            Create
          </button>
          <button type="button" onClick={() => setShowNewFolder(false)} className="text-xs text-slate-400">
            Cancel
          </button>
        </form>
      )}

      {/* Toolbar: Breadcrumbs, Search, Filter, Sort, Bulk Delete */}
      <div className="cv-card flex flex-wrap items-center justify-between gap-3 p-3.5">
        <div className="flex flex-wrap items-center gap-1.5 text-xs">
          <button
            onClick={() => setCurrentFolderId(null)}
            className="rounded-lg px-2 py-1 font-medium text-indigo-500 hover:bg-indigo-500/10 dark:text-cyan-300"
          >
            Root
          </button>
          {breadcrumbs.map((b) => (
            <div key={b.id} className="flex items-center gap-1">
              <ChevronRight className="h-3.5 w-3.5 text-slate-400" />
              <button
                onClick={() => setCurrentFolderId(b.id)}
                className="rounded-lg px-2 py-1 font-medium text-slate-700 hover:bg-slate-200 dark:text-slate-200 dark:hover:bg-navy-800"
              >
                {b.folderName}
              </button>
            </div>
          ))}
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <div className="relative">
            <Search className="absolute left-2.5 top-2 h-3.5 w-3.5 text-slate-400" />
            <input
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Search files..."
              className="rounded-xl border border-slate-300 bg-white py-1.5 pl-8 pr-3 text-xs dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
            />
          </div>

          <select
            aria-label="Filter by provider connection"
            value={selectedConnectionId}
            onChange={(e) => {
              setSelectedConnectionId(e.target.value);
              setCurrentFolderId(null);
            }}
            className="rounded-xl border border-slate-300 bg-white px-2.5 py-1.5 text-xs dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
          >
            <option value="">All Providers</option>
            {connections.map((c) => (
              <option key={c.id} value={c.id}>
                {c.connectionName}
              </option>
            ))}
          </select>

          <select
            aria-label="Sort files"
            value={`${sortBy}:${sortDir}`}
            onChange={(e) => {
              const [sb, sd] = e.target.value.split(':') as ['name' | 'size' | 'modified', 'asc' | 'desc'];
              setSortBy(sb);
              setSortDir(sd);
            }}
            className="rounded-xl border border-slate-300 bg-white px-2.5 py-1.5 text-xs dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
          >
            <option value="name:asc">Name (A–Z)</option>
            <option value="name:desc">Name (Z–A)</option>
            <option value="size:desc">Largest First</option>
            <option value="modified:desc">Newest First</option>
          </select>

          {selectedIds.size > 0 && (
            <button
              onClick={handleBulkDelete}
              className="inline-flex items-center gap-1 rounded-xl bg-rose-600 px-3 py-1.5 text-xs font-medium text-white hover:bg-rose-500"
            >
              <Trash2 className="h-3.5 w-3.5" />
              {viewMode === 'trash' ? `Delete Forever (${selectedIds.size})` : `Trash (${selectedIds.size})`}
            </button>
          )}

          <div className="flex rounded-xl border border-slate-300 p-0.5 dark:border-indigo-500/30">
            <button
              onClick={() => setLayout('list')}
              aria-label="List view"
              className={`rounded-lg p-1 ${layout === 'list' ? 'bg-indigo-600 text-white' : 'text-slate-400'}`}
            >
              <ListIcon className="h-3.5 w-3.5" />
            </button>
            <button
              onClick={() => setLayout('grid')}
              aria-label="Grid view"
              className={`rounded-lg p-1 ${layout === 'grid' ? 'bg-indigo-600 text-white' : 'text-slate-400'}`}
            >
              <Grid3X3 className="h-3.5 w-3.5" />
            </button>
          </div>
        </div>
      </div>

      {/* Folders + Files */}
      {folders.length === 0 && files.length === 0 ? (
        <div className="cv-card p-12 text-center text-sm text-slate-400">
          {viewMode === 'trash' ? 'Trash is empty.' : 'No files or folders here yet. Drag and drop files to upload.'}
        </div>
      ) : layout === 'grid' ? (
        <div className="grid gap-3 sm:grid-cols-2 md:grid-cols-3 lg:grid-cols-4">
          {folders.map((folder) => (
            <div
              key={folder.id}
              className="cv-card flex cursor-pointer items-center justify-between p-4 hover:border-cyan-400/50"
              onClick={() => !folder.trashed && setCurrentFolderId(folder.id)}
            >
              <div className="flex min-w-0 items-center gap-3">
                <Folder className="h-5 w-5 shrink-0 text-amber-400" />
                <span className="truncate text-sm font-medium">{folder.folderName}</span>
              </div>
              {folder.trashed && (
                <button
                  onClick={(e) => {
                    e.stopPropagation();
                    api.restoreFolder(folder.id).then(loadContent);
                  }}
                  className="text-xs text-cyan-400"
                >
                  Restore
                </button>
              )}
            </div>
          ))}
          {files.map((file) => (
            <div key={file.id} className="cv-card flex flex-col justify-between p-4">
              <div className="flex items-start justify-between gap-2">
                <button
                  onClick={() => toggleSelect(file.id)}
                  className={`rounded p-0.5 ${selectedIds.has(file.id) ? 'text-cyan-400' : 'text-slate-500'}`}
                >
                  <CheckSquare className="h-4 w-4" />
                </button>
                <span className="rounded-md bg-indigo-500/15 px-2 py-0.5 font-mono text-[10px] text-indigo-300">
                  {providerShortBadge(file.provider)}
                </span>
              </div>
              <div className="my-3">
                <FileIcon className="mb-2 h-8 w-8 text-indigo-400" />
                <p className="truncate text-sm font-medium text-slate-900 dark:text-white">{file.fileName}</p>
                <p className="text-xs text-slate-500">{formatBytes(file.fileSize)}</p>
              </div>
              <div className="flex items-center justify-between border-t border-slate-200 pt-2.5 dark:border-indigo-500/15">
                <button onClick={() => setPreviewFile(file)} className="text-xs text-cyan-400 hover:underline">
                  Preview
                </button>
                <button onClick={() => handleDownload(file)} className="text-xs text-indigo-400 hover:underline">
                  Download
                </button>
              </div>
            </div>
          ))}
        </div>
      ) : (
        <div className="cv-card overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead className="border-b border-slate-200 text-slate-500 dark:border-indigo-500/20 dark:text-slate-400">
              <tr>
                <th className="w-8 p-3"></th>
                <th className="p-3">Name</th>
                <th className="p-3">Provider</th>
                <th className="p-3">Size</th>
                <th className="p-3">Modified</th>
                <th className="p-3 text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-200 dark:divide-indigo-500/15">
              {folders.map((folder) => (
                <tr key={folder.id} className="hover:bg-slate-50 dark:hover:bg-navy-800/40">
                  <td className="p-3"></td>
                  <td className="p-3">
                    <button
                      onClick={() => !folder.trashed && setCurrentFolderId(folder.id)}
                      className="flex items-center gap-2 font-medium text-slate-900 dark:text-white"
                    >
                      <Folder className="h-4 w-4 text-amber-400" />
                      {folder.folderName}
                    </button>
                  </td>
                  <td className="p-3 text-slate-400">Folder</td>
                  <td className="p-3">—</td>
                  <td className="p-3 text-slate-400">{formatDate(folder.updatedAt)}</td>
                  <td className="p-3 text-right">
                    {folder.trashed ? (
                      <div className="inline-flex gap-2">
                        <button
                          onClick={() => api.restoreFolder(folder.id).then(loadContent)}
                          className="text-cyan-400 hover:underline"
                        >
                          Restore
                        </button>
                        <button
                          onClick={() => api.deleteFolder(folder.id, true).then(loadContent)}
                          className="text-rose-400 hover:underline"
                        >
                          Delete Forever
                        </button>
                      </div>
                    ) : (
                      <button
                        onClick={() => api.deleteFolder(folder.id, false).then(loadContent)}
                        className="text-slate-400 hover:text-rose-400"
                      >
                        <Trash2 className="inline h-3.5 w-3.5" />
                      </button>
                    )}
                  </td>
                </tr>
              ))}
              {files.map((file) => (
                <tr key={file.id} className="hover:bg-slate-50 dark:hover:bg-navy-800/40">
                  <td className="p-3">
                    <input
                      type="checkbox"
                      checked={selectedIds.has(file.id)}
                      onChange={() => toggleSelect(file.id)}
                    />
                  </td>
                  <td className="p-3">
                    <div className="flex items-center gap-2 font-medium text-slate-900 dark:text-white">
                      <FileIcon className="h-4 w-4 text-indigo-400" />
                      <span>{file.fileName}</span>
                    </div>
                  </td>
                  <td className="p-3">
                    <span className="rounded-md bg-indigo-500/15 px-2 py-0.5 font-mono text-[11px] text-indigo-300">
                      {file.connectionName} ({providerShortBadge(file.provider)})
                    </span>
                  </td>
                  <td className="p-3 font-mono">{formatBytes(file.fileSize)}</td>
                  <td className="p-3 text-slate-400">{formatDate(file.lastModified)}</td>
                  <td className="p-3 text-right">
                    <div className="inline-flex items-center gap-2">
                      {!file.trashed ? (
                        <>
                          <button onClick={() => setPreviewFile(file)} title="Preview" className="text-cyan-400">
                            <Eye className="h-3.5 w-3.5" />
                          </button>
                          <button onClick={() => handleDownload(file)} title="Download" className="text-indigo-400">
                            <Download className="h-3.5 w-3.5" />
                          </button>
                          <button
                            onClick={() => api.starFile(file.id, !file.starred).then(loadContent)}
                            title="Star"
                            className={file.starred ? 'text-amber-400' : 'text-slate-400'}
                          >
                            <Star className="h-3.5 w-3.5" fill={file.starred ? 'currentColor' : 'none'} />
                          </button>
                          <button
                            onClick={() => {
                              setRenamingFile(file);
                              setRenameValue(file.fileName);
                            }}
                            title="Rename"
                            className="text-slate-400 hover:text-white"
                          >
                            <Pencil className="h-3.5 w-3.5" />
                          </button>
                          <button
                            onClick={() => setCopyMoveTarget({ file, action: 'move' })}
                            title="Copy / Move"
                            className="text-violet-400"
                          >
                            <ArrowRightLeft className="h-3.5 w-3.5" />
                          </button>
                          <button
                            onClick={() => api.trashFile(file.id).then(loadContent)}
                            title="Move to Trash"
                            className="text-slate-400 hover:text-rose-400"
                          >
                            <Trash2 className="h-3.5 w-3.5" />
                          </button>
                        </>
                      ) : (
                        <>
                          <button
                            onClick={() => api.restoreFile(file.id).then(loadContent)}
                            className="inline-flex items-center gap-1 text-cyan-400 hover:underline"
                          >
                            <RotateCcw className="h-3.5 w-3.5" /> Restore
                          </button>
                          <button
                            onClick={() =>
                              api
                                .deleteFile(file.id, true)
                                .then(async () => {
                                  await loadContent();
                                  await onDataChanged();
                                })
                                .catch((e) => setError(e))
                            }
                            className="text-rose-400 hover:underline"
                          >
                            Delete Forever
                          </button>
                        </>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {/* Rename Modal */}
      {renamingFile && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/75 p-4">
          <form onSubmit={handleRenameSubmit} className="cv-card w-full max-w-md space-y-4 p-5">
            <div className="flex items-center justify-between">
              <h3 className="font-semibold text-white">Safe Rename (Copy + Verify + Delete)</h3>
              <button type="button" onClick={() => setRenamingFile(null)}>
                <X className="h-4 w-4 text-slate-400" />
              </button>
            </div>
            <input
              required
              value={renameValue}
              onChange={(e) => setRenameValue(e.target.value)}
              className="w-full rounded-xl border border-indigo-500/30 bg-navy-950 px-3 py-2 text-sm text-white"
            />
            <div className="flex justify-end gap-2">
              <button type="button" onClick={() => setRenamingFile(null)} className="px-3 py-1.5 text-xs text-slate-400">
                Cancel
              </button>
              <button type="submit" className="rounded-xl bg-indigo-600 px-4 py-1.5 text-xs font-semibold text-white">
                Rename
              </button>
            </div>
          </form>
        </div>
      )}

      {/* Copy / Move Modal */}
      {copyMoveTarget && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/75 p-4">
          <form onSubmit={handleCopyMoveSubmit} className="cv-card w-full max-w-md space-y-4 p-5">
            <div className="flex items-center justify-between">
              <h3 className="font-semibold text-white">Transfer File: {copyMoveTarget.file.fileName}</h3>
              <button type="button" onClick={() => setCopyMoveTarget(null)}>
                <X className="h-4 w-4 text-slate-400" />
              </button>
            </div>
            <div className="flex gap-2">
              <button
                type="button"
                onClick={() => setCopyMoveTarget({ ...copyMoveTarget, action: 'copy' })}
                className={`flex-1 rounded-xl py-2 text-xs font-medium ${
                  copyMoveTarget.action === 'copy' ? 'bg-indigo-600 text-white' : 'bg-navy-950 text-slate-400'
                }`}
              >
                Copy (Keep Source)
              </button>
              <button
                type="button"
                onClick={() => setCopyMoveTarget({ ...copyMoveTarget, action: 'move' })}
                className={`flex-1 rounded-xl py-2 text-xs font-medium ${
                  copyMoveTarget.action === 'move' ? 'bg-indigo-600 text-white' : 'bg-navy-950 text-slate-400'
                }`}
              >
                Move (Verify then Delete)
              </button>
            </div>
            <div>
              <label className="mb-1 block text-xs text-slate-400">Destination Provider</label>
              <select
                value={destConnId}
                onChange={(e) => setDestConnId(e.target.value)}
                className="w-full rounded-xl border border-indigo-500/30 bg-navy-950 px-3 py-2 text-sm text-white"
              >
                {connections.map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.connectionName} ({providerShortBadge(c.provider)})
                  </option>
                ))}
              </select>
            </div>
            <div className="flex justify-end gap-2">
              <button type="button" onClick={() => setCopyMoveTarget(null)} className="px-3 py-1.5 text-xs text-slate-400">
                Cancel
              </button>
              <button type="submit" className="rounded-xl bg-indigo-600 px-4 py-1.5 text-xs font-semibold text-white">
                Execute {copyMoveTarget.action === 'copy' ? 'Copy' : 'Move'}
              </button>
            </div>
          </form>
        </div>
      )}

      <FilePreviewModal file={previewFile} onClose={() => setPreviewFile(null)} />
    </div>
  );
}
