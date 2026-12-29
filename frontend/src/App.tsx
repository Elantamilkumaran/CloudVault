import { useCallback, useEffect, useState } from 'react';
import {
  ArrowRightLeft,
  Clock,
  Cloud,
  FolderOpen,
  LayoutDashboard,
  LogOut,
  Menu,
  Moon,
  Settings,
  ShieldCheck,
  Star,
  Sun,
  Trash2,
  X,
} from 'lucide-react';
import { api, clearStoredTokens, getStoredAccessToken } from './api/client';
import type {
  CostProtectionStatus,
  FileItem,
  StorageConnection,
  TransferItem,
  UserProfile,
  UserSettings,
} from './types/cloudvault';
import { AuthPage } from './pages/AuthPage';
import { DashboardPage } from './pages/DashboardPage';
import { FilesPage } from './pages/FilesPage';
import { ConnectionsPage } from './pages/ConnectionsPage';
import { CostProtectionPage } from './pages/CostProtectionPage';
import { TransfersPage } from './pages/TransfersPage';
import { SettingsPage } from './pages/SettingsPage';

type NavTab =
  | 'dashboard'
  | 'files'
  | 'recent'
  | 'starred'
  | 'trash'
  | 'transfers'
  | 'connections'
  | 'cost-protection'
  | 'settings';

export function App() {
  const [user, setUser] = useState<UserProfile | null>(null);
  const [settings, setSettings] = useState<UserSettings>({ theme: 'dark', defaultStorageProvider: null });
  const [bootstrapping, setBootstrapping] = useState(true);
  const [activeTab, setActiveTab] = useState<NavTab>('dashboard');
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);

  const [connections, setConnections] = useState<StorageConnection[]>([]);
  const [costStatus, setCostStatus] = useState<CostProtectionStatus | null>(null);
  const [recentFiles, setRecentFiles] = useState<FileItem[]>([]);
  const [transfers, setTransfers] = useState<TransferItem[]>([]);

  useEffect(() => {
    const root = document.documentElement;
    if (settings.theme === 'dark') root.classList.add('dark');
    else root.classList.remove('dark');
  }, [settings.theme]);

  const refreshWorkspace = useCallback(async () => {
    try {
      const [conns, status, recent, xfers] = await Promise.all([
        api.listConnections(),
        api.getCostProtectionStatus(),
        api.listFiles({ recent: true }),
        api.listTransfers(),
      ]);
      setConnections(conns);
      setCostStatus(status);
      setRecentFiles(recent);
      setTransfers(xfers);
    } catch {
      // handled per-page if needed
    }
  }, []);

  useEffect(() => {
    const token = getStoredAccessToken();
    if (!token) {
      setBootstrapping(false);
      return;
    }
    Promise.all([api.getProfile(), api.getSettings()])
      .then(async ([profile, userSettings]) => {
        setUser(profile);
        setSettings(userSettings);
        await refreshWorkspace();
      })
      .catch(() => {
        clearStoredTokens();
        setUser(null);
      })
      .finally(() => setBootstrapping(false));
  }, [refreshWorkspace]);

  const handleAuthenticated = async (loggedInUser: UserProfile) => {
    setUser(loggedInUser);
    try {
      setSettings(await api.getSettings());
    } catch {
      // keep default
    }
    await refreshWorkspace();
  };

  const handleLogout = async () => {
    await api.logout();
    setUser(null);
    setConnections([]);
    setCostStatus(null);
    setRecentFiles([]);
    setTransfers([]);
  };

  const toggleThemeQuick = async () => {
    const nextTheme = settings.theme === 'dark' ? 'light' : 'dark';
    setSettings({ ...settings, theme: nextTheme });
    try {
      await api.updateSettings(nextTheme, settings.defaultStorageProvider);
    } catch {
      // ignore offline
    }
  };

  if (bootstrapping) {
    return (
      <div className="flex min-h-screen items-center justify-center bg-navy-950 text-sm text-slate-300">
        Initializing CloudVault...
      </div>
    );
  }

  if (!user) {
    return <AuthPage onAuthenticated={handleAuthenticated} />;
  }

  const navItems: { id: NavTab; label: string; icon: typeof LayoutDashboard }[] = [
    { id: 'dashboard', label: 'Dashboard', icon: LayoutDashboard },
    { id: 'files', label: 'My Files', icon: FolderOpen },
    { id: 'recent', label: 'Recent', icon: Clock },
    { id: 'starred', label: 'Starred', icon: Star },
    { id: 'trash', label: 'Trash', icon: Trash2 },
    { id: 'transfers', label: 'Transfers', icon: ArrowRightLeft },
    { id: 'connections', label: 'Storage Connections', icon: Cloud },
    { id: 'cost-protection', label: 'Usage & Cost Protection', icon: ShieldCheck },
    { id: 'settings', label: 'Settings', icon: Settings },
  ];

  return (
    <div className="flex min-h-screen bg-slate-100 text-slate-900 dark:bg-navy-950 dark:text-slate-100">
      {/* Sidebar */}
      <aside
        className={`fixed inset-y-0 left-0 z-40 flex w-64 flex-col border-r border-slate-200 bg-white/95 p-4 backdrop-blur-xl transition-transform dark:border-indigo-500/20 dark:bg-navy-900/95 lg:static lg:translate-x-0 ${
          mobileMenuOpen ? 'translate-x-0' : '-translate-x-full'
        }`}
      >
        <div className="mb-6 flex items-center justify-between px-2">
          <div className="flex items-center gap-2.5">
            <img
              src="/cloudvault-logo.png"
              alt="CloudVault logo"
              className="h-9 w-9 rounded-xl object-contain bg-white/10 p-1 shadow-md shadow-indigo-600/20"
            />
            <div>
              <div className="text-base font-bold tracking-tight">CloudVault</div>
              <div className="text-[10px] font-medium uppercase tracking-wider text-cyan-500">
                Zero-Overage BYOS
              </div>
            </div>
          </div>
          <button onClick={() => setMobileMenuOpen(false)} className="lg:hidden">
            <X className="h-5 w-5 text-slate-400" />
          </button>
        </div>

        <nav className="flex-1 space-y-1">
          {navItems.map((item) => {
            const Icon = item.icon;
            const active = activeTab === item.id;
            return (
              <button
                key={item.id}
                onClick={() => {
                  setActiveTab(item.id);
                  setMobileMenuOpen(false);
                }}
                className={`flex w-full items-center gap-3 rounded-xl px-3 py-2.5 text-left text-xs font-medium transition ${
                  active
                    ? 'bg-gradient-to-r from-indigo-600 to-violet-600 text-white shadow-md shadow-indigo-600/20'
                    : 'text-slate-600 hover:bg-slate-100 dark:text-slate-300 dark:hover:bg-navy-800/70'
                }`}
              >
                <Icon className="h-4 w-4 shrink-0" />
                <span>{item.label}</span>
              </button>
            );
          })}
        </nav>

        <div className="mt-4 space-y-2 border-t border-slate-200 pt-4 dark:border-indigo-500/20">
          <div className="flex items-center justify-between px-2 text-xs">
            <span className="truncate font-medium">{user.name}</span>
            <button
              onClick={toggleThemeQuick}
              aria-label="Toggle theme"
              className="rounded-lg p-1.5 text-slate-400 hover:bg-slate-200 dark:hover:bg-navy-800"
            >
              {settings.theme === 'dark' ? <Sun className="h-4 w-4" /> : <Moon className="h-4 w-4" />}
            </button>
          </div>
          <button
            onClick={handleLogout}
            className="flex w-full items-center gap-2 rounded-xl px-3 py-2 text-xs font-medium text-rose-400 hover:bg-rose-500/10"
          >
            <LogOut className="h-4 w-4" /> Sign Out
          </button>
        </div>
      </aside>

      {/* Main Content */}
      <div className="flex min-w-0 flex-1 flex-col">
        <header className="flex items-center justify-between border-b border-slate-200 bg-white/80 px-4 py-3 backdrop-blur-md dark:border-indigo-500/20 dark:bg-navy-900/70 lg:hidden">
          <button onClick={() => setMobileMenuOpen(true)} className="rounded-lg p-1.5">
            <Menu className="h-5 w-5" />
          </button>
          <span className="font-bold">CloudVault</span>
          <span className="rounded-full bg-emerald-500/15 px-2 py-0.5 text-[10px] font-medium text-emerald-400">
            Protected
          </span>
        </header>

        <main className="mx-auto w-full max-w-7xl flex-1 p-5 sm:p-8">
          {activeTab === 'dashboard' && (
            <DashboardPage
              connections={connections}
              costStatus={costStatus}
              recentFiles={recentFiles}
              transfers={transfers}
              onNavigate={(tab) => setActiveTab(tab as NavTab)}
            />
          )}
          {activeTab === 'files' && (
            <FilesPage viewMode="all" connections={connections} onDataChanged={refreshWorkspace} />
          )}
          {activeTab === 'recent' && (
            <FilesPage viewMode="recent" connections={connections} onDataChanged={refreshWorkspace} />
          )}
          {activeTab === 'starred' && (
            <FilesPage viewMode="starred" connections={connections} onDataChanged={refreshWorkspace} />
          )}
          {activeTab === 'trash' && (
            <FilesPage viewMode="trash" connections={connections} onDataChanged={refreshWorkspace} />
          )}
          {activeTab === 'transfers' && (
            <TransfersPage
              connections={connections}
              files={recentFiles}
              transfers={transfers}
              onRefresh={refreshWorkspace}
            />
          )}
          {activeTab === 'connections' && (
            <ConnectionsPage connections={connections} onRefresh={refreshWorkspace} />
          )}
          {activeTab === 'cost-protection' && (
            <CostProtectionPage status={costStatus} onRefresh={refreshWorkspace} />
          )}
          {activeTab === 'settings' && (
            <SettingsPage
              user={user}
              settings={settings}
              onUserUpdated={setUser}
              onSettingsUpdated={setSettings}
              onAccountDeleted={() => setUser(null)}
            />
          )}
        </main>
      </div>
    </div>
  );
}

export default App;
