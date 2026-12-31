using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text.Json;

namespace DocumentSlider
{
    public sealed class AlbumEntry
    {
        public string P { get; set; }   // full path
        public int K { get; set; }      // kind
        public string M { get; set; }   // optional user text mark
    }

    public sealed class Album
    {
        public string Id { get; set; } = Guid.NewGuid().ToString("N");
        public string Name { get; set; } = "";
        public List<AlbumEntry> Items { get; set; } = new List<AlbumEntry>(); // list order = manual order
    }

    sealed class AlbumFile
    {
        public List<Album> Albums { get; set; } = new List<Album>();
    }

    /// <summary>Albums persisted as JSON in %APPDATA%\DocumentSlider\albums.json. List order is the manual order.</summary>
    public sealed class AlbumStore
    {
        public static readonly AlbumStore Instance = new AlbumStore();
        readonly string file = Path.Combine(Settings.DataDir, "albums.json");
        AlbumFile data = new AlbumFile();

        AlbumStore()
        {
            try
            {
                if (File.Exists(file))
                    data = JsonSerializer.Deserialize<AlbumFile>(File.ReadAllText(file), new JsonSerializerOptions { PropertyNameCaseInsensitive = true })
                           ?? new AlbumFile();
            }
            catch { data = new AlbumFile(); }
        }

        public IReadOnlyList<Album> Albums => data.Albums;

        public void Save()
        {
            try
            {
                string tmp = file + ".tmp";
                File.WriteAllText(tmp, JsonSerializer.Serialize(data, new JsonSerializerOptions { WriteIndented = true }));
                if (File.Exists(file)) File.Replace(tmp, file, null);
                else File.Move(tmp, file);
            }
            catch { }
        }

        public Album Create(string name)
        {
            var a = new Album { Name = name };
            data.Albums.Add(a);
            Save();
            return a;
        }

        public void Rename(Album a, string name)
        {
            a.Name = name;
            Save();
        }

        public void Delete(Album a)
        {
            data.Albums.Remove(a);
            Save();
        }

        /// <summary>Appends items (skipping ones already in the album). Returns the number added.</summary>
        public int Add(Album a, IEnumerable<MediaItem> items)
        {
            var have = new HashSet<string>(a.Items.Select(e => e.P), StringComparer.OrdinalIgnoreCase);
            int added = 0;
            foreach (var m in items)
            {
                if (have.Add(m.Path))
                {
                    a.Items.Add(new AlbumEntry { P = m.Path, K = m.Kind });
                    added++;
                }
            }
            if (added > 0) Save();
            return added;
        }

        public void Remove(Album a, IEnumerable<int> indices)
        {
            foreach (int i in indices.Distinct().OrderByDescending(i => i))
                if (i >= 0 && i < a.Items.Count) a.Items.RemoveAt(i);
            Save();
        }

        /// <summary>
        /// Moves the items at <paramref name="indices"/> (kept in their relative order) so that the first of them ends up at
        /// index <paramref name="newFirst"/>. Returns the final index of the first moved item.
        /// </summary>
        public int MoveBlock(Album a, IList<int> indices, int newFirst)
        {
            var idx = indices.Where(i => i >= 0 && i < a.Items.Count).Distinct().OrderBy(i => i).ToList();
            if (idx.Count == 0) return 0;
            var moved = idx.Select(i => a.Items[i]).ToList();
            var rest = new List<AlbumEntry>();
            for (int i = 0; i < a.Items.Count; i++) if (!idx.Contains(i)) rest.Add(a.Items[i]);
            int pos = Math.Max(0, Math.Min(newFirst, rest.Count));
            rest.InsertRange(pos, moved);
            a.Items = rest;
            Save();
            return pos;
        }

        public void SetMark(Album a, IEnumerable<int> indices, string mark)
        {
            string trimmed = mark?.Trim() ?? "";
            bool changed = false;
            foreach (int i in indices.Distinct())
            {
                if (i >= 0 && i < a.Items.Count)
                {
                    string next = trimmed.Length == 0 ? null : trimmed;
                    if (!string.Equals(a.Items[i].M, next, StringComparison.Ordinal))
                    {
                        a.Items[i].M = next;
                        changed = true;
                    }
                }
            }
            if (changed) Save();
        }

        public List<MediaItem> Resolve(Album a)
        {
            return a.Items.Select(e => MediaItem.FromPath(e.P, e.K, e.M)).ToList();
        }
    }
}
