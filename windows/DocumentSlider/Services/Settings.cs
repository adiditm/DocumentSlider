using System;
using System.Collections.Generic;
using System.IO;
using System.Text.Json;

namespace DocumentSlider
{
    public sealed class SettingsData
    {
        public int Mask { get; set; } = Kinds.All;
        /// <summary>True: a PDF is shown as one slide per page. False: one scrolling document.</summary>
        public bool PdfSlide { get; set; }
        public string PenColor { get; set; } = "#FFE53935";
        public double PenWidth { get; set; } = 0.007;
        public string LastFolder { get; set; }
        public string LastPhotoFolder { get; set; }
        public List<string> Recent { get; set; } = new List<string>();
        public List<string> ExtraRoots { get; set; } = new List<string>();
    }

    /// <summary>Small JSON settings file in %APPDATA%\DocumentSlider.</summary>
    public static class Settings
    {
        public static string DataDir
        {
            get
            {
                string d = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "DocumentSlider");
                Directory.CreateDirectory(d);
                return d;
            }
        }

        static readonly string FilePath = Path.Combine(DataDir, "settings.json");
        public static SettingsData Data { get; private set; } = Load();

        static SettingsData Load()
        {
            try
            {
                if (File.Exists(FilePath))
                    return JsonSerializer.Deserialize<SettingsData>(File.ReadAllText(FilePath),
                        new JsonSerializerOptions { PropertyNameCaseInsensitive = true }) ?? new SettingsData();
            }
            catch { }
            return new SettingsData();
        }

        public static void Save()
        {
            try
            {
                File.WriteAllText(FilePath, JsonSerializer.Serialize(Data, new JsonSerializerOptions { WriteIndented = true }));
            }
            catch { }
        }

        public static void AddRecent(string folder)
        {
            Data.LastFolder = folder;
            Data.Recent.RemoveAll(f => string.Equals(f, folder, StringComparison.OrdinalIgnoreCase));
            Data.Recent.Insert(0, folder);
            if (Data.Recent.Count > 8) Data.Recent.RemoveRange(8, Data.Recent.Count - 8);
            Save();
        }
    }
}
