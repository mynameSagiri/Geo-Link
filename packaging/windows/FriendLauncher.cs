using System;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Net;
using System.Reflection;
using System.Threading.Tasks;
using System.Windows.Forms;
using System.Web.Script.Serialization;
using System.Collections.Generic;

[assembly: AssemblyTitle("GeoLink")]
[assembly: AssemblyProduct("GeoLink")]
[assembly: AssemblyDescription("Клиент GeoLink для Windows x64")]
[assembly: AssemblyVersion("1.5.1.0")]

internal static class ClientFiles
{
    internal static readonly string Root = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "GeoLinkFriend");
    internal static readonly string Preferences = Path.Combine(Root, "invite-" + ResourceText("payload.id").Substring(0, 16) + ".txt");

    internal static string ResourceText(string name)
    {
        using (var stream = Assembly.GetExecutingAssembly().GetManifestResourceStream(name))
        using (var reader = new StreamReader(stream)) return reader.ReadToEnd().Trim();
    }

    internal static string Prepare()
    {
        Directory.CreateDirectory(Root);
        string version = Path.Combine(Root, "client-" + ResourceText("payload.id").Substring(0, 16));
        if (File.Exists(Path.Combine(version, "ready"))) return version;
        string staging = Path.Combine(Root, ".install-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(staging);
        try
        {
            using (var stream = Assembly.GetExecutingAssembly().GetManifestResourceStream("payload.zip"))
            using (var archive = new ZipArchive(stream, ZipArchiveMode.Read))
            {
                foreach (var entry in archive.Entries)
                {
                    string full = Path.GetFullPath(Path.Combine(staging, entry.FullName));
                    if (!full.StartsWith(staging + Path.DirectorySeparatorChar, StringComparison.OrdinalIgnoreCase))
                        throw new InvalidDataException("Ошибка структуры пакета.");
                    if (entry.Name.Length == 0) {Directory.CreateDirectory(full); continue;}
                    Directory.CreateDirectory(Path.GetDirectoryName(full));
                    using (var source = entry.Open())
                    using (var target = File.Create(full)) source.CopyTo(target);
                }
            }
            File.WriteAllText(Path.Combine(staging, "ready"), "GeoLink");
            try { Directory.Move(staging, version); }
            catch (IOException) { if (!File.Exists(Path.Combine(version, "ready"))) throw; }
            return version;
        }
        finally { if (Directory.Exists(staging)) Directory.Delete(staging, true); }
    }

    internal static void VerifyServer(string address)
    {
        Uri uri;
        if (!Uri.TryCreate(address, UriKind.Absolute, out uri) || uri.Scheme != "https" ||
            uri.UserInfo.Length != 0 || uri.Query.Length != 0 || uri.Fragment.Length != 0 || !uri.AbsolutePath.EndsWith("/api"))
            throw new InvalidDataException("Вставьте полную HTTPS-ссылку приглашения, заканчивающуюся на /api.");
        ServicePointManager.SecurityProtocol = SecurityProtocolType.Tls12;
        var request = (HttpWebRequest)WebRequest.Create(address + "/health");
        request.Timeout = 10000;
        request.ReadWriteTimeout = 10000;
        request.AllowAutoRedirect = false;
        request.UserAgent = "GeoLinkDesktop/1.0";
        try
        {
            using (var response = (HttpWebResponse)request.GetResponse())
            using (var reader = new StreamReader(response.GetResponseStream()))
            {
                var parsed = new JavaScriptSerializer().Deserialize<Dictionary<string,string>>(reader.ReadToEnd());
                if (response.StatusCode != HttpStatusCode.OK || parsed["service"] != "GeoLink" || parsed["status"] != "ok")
                    throw new InvalidDataException();
            }
        }
        catch (Exception)
        {
            throw new IOException("Сервер недоступен. Проверьте подключение или попросите актуальную ссылку приглашения.");
        }
    }

    internal static void Open(string directory, string address)
    {
        string lib = Path.Combine(directory, "lib");
        string modules = String.Join(";", Directory.GetFiles(lib, "javafx-*-win.jar"));
        var libraries = Directory.GetFiles(lib, "*.jar").Where(file => !Path.GetFileName(file).StartsWith("javafx-", StringComparison.OrdinalIgnoreCase));
        string classes = Path.Combine(directory, "client.jar") + ";" + String.Join(";", libraries);
        var start = new ProcessStartInfo(Path.Combine(directory, "runtime", "bin", "javaw.exe"));
        start.WorkingDirectory = directory;
        start.UseShellExecute = false;
        start.Arguments = "-Dfile.encoding=UTF-8 -Djava.net.useSystemProxies=true --module-path \"" + modules +
            "\" --add-modules javafx.controls -cp \"" + classes + "\" ru.geolink.desktop.Launcher";
        start.EnvironmentVariables["GEOLINK_API"] = address;
        using (var process = Process.Start(start))
        {
            if (process.WaitForExit(1200)) throw new IOException("Клиент завершился при запуске. Код " + process.ExitCode);
        }
    }
}

internal sealed class ConnectWindow : Form
{
    readonly TextBox link = new TextBox();
    readonly Label status = new Label();
    readonly Button connect = new Button();
    bool busy;

    internal ConnectWindow()
    {
        Text = "GeoLink";
        Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath);
        StartPosition = FormStartPosition.CenterScreen;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        AutoScaleMode = AutoScaleMode.Dpi;
        ClientSize = new Size(520, 260);
        Font = new Font("Segoe UI", 10);
        BackColor = Color.FromArgb(25,34,38);
        ForeColor = Color.WhiteSmoke;
        var title = new Label { Text = "GeoLink", AutoSize = true, Font = new Font("Segoe UI", 23, FontStyle.Bold), Location = new Point(22,14) };
        var caption = new Label { Text = "Ссылка приглашения", AutoSize = true, Location = new Point(24,70) };
        link.SetBounds(24,96,472,30);
        link.Text = File.Exists(ClientFiles.Preferences) ? File.ReadAllText(ClientFiles.Preferences).Trim() : ClientFiles.ResourceText("invite");
        status.SetBounds(24,137,470,60);
        connect.Text = "Подключиться";
        connect.SetBounds(24,201,156,36);
        connect.BackColor = Color.FromArgb(192,225,162);
        connect.ForeColor = Color.FromArgb(25,34,38);
        connect.FlatStyle = FlatStyle.Flat;
        Controls.AddRange(new Control[]{title,caption,link,status,connect});
        AcceptButton = connect;
        connect.Click += async (s,e) => await Launch();
        Shown += async (s,e) => await Launch();
    }

    private async Task Launch()
    {
        if (busy) return;
        busy = true;
        connect.Enabled = false;
        link.ReadOnly = true;
        string address = link.Text.Trim().TrimEnd('/');
        try
        {
            status.Text = "Проверяем связь с сервером друга…";
            await Task.Run(() => ClientFiles.VerifyServer(address));
            if (IsDisposed) return;
            status.Text = "Подготавливаем приложение и открываем карту…";
            await Task.Run(() =>
            {
                string directory = ClientFiles.Prepare();
                ClientFiles.Open(directory, address);
                File.WriteAllText(ClientFiles.Preferences, address);
            });
            Close();
        }
        catch (Exception ex)
        {
            if (!IsDisposed) { status.Text = ex.Message; link.ReadOnly = false; connect.Enabled = true; link.SelectAll(); }
        }
        finally { busy = false; }
    }

    [STAThread] public static void Main()
    {
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        Application.Run(new ConnectWindow());
    }
}
