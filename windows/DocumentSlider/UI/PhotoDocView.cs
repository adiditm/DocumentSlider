using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace DocumentSlider
{
    /// <summary>
    /// "Foto Dokumen": pick one or more photos of sheet music / printed documents (e.g. taken with a phone),
    /// trim the margins or adjust the 4 corners with a magnifier loupe (perspective-corrected), save the result as
    /// a JPEG into the Windows camera folder (Pictures\Camera Roll) and open it / add it directly to an album.
    /// </summary>
    public sealed class PhotoDocView : UserControl, IView
    {
        const int MaxLoadEdge = 4096;

        readonly MainWindow main;
        readonly Album album;
        readonly DocumentCropControl crop = new DocumentCropControl();
        readonly TextBlock hint = new TextBlock();
        readonly TextBlock emptyMsg = new TextBlock();
        readonly ProgressBar busy = new ProgressBar { IsIndeterminate = true, Height = 4, VerticalAlignment = VerticalAlignment.Top, Visibility = Visibility.Collapsed };
        readonly Border editBar = new Border();
        readonly Border doneBar = new Border();
        readonly TextBlock doneText = new TextBlock();
        readonly List<Button> editButtons = new List<Button>();
        readonly Queue<string> pending = new Queue<string>();

        Button openBtn, addAlbumBtn, nextBtn;
        BitmapSource working;
        string currentName;
        int batchTotal, batchIndex;
        bool saving, loading, released;
        MediaItem saved;

        public string Title => "Foto Dokumen";

        public PhotoDocView(MainWindow main, Album album)
        {
            this.main = main;
            this.album = album;
            Background = new SolidColorBrush(Color.FromRgb(0x11, 0x16, 0x1D));
            AllowDrop = true;
            Drop += (s, e) =>
            {
                if (e.Data.GetData(DataFormats.FileDrop) is string[] files) EnqueueFiles(files);
            };
            Unloaded += (s, e) => released = true;

            var root = new DockPanel();

            // top hint
            hint.Foreground = new SolidColorBrush(Color.FromRgb(0xE2, 0xE8, 0xF0));
            hint.FontSize = 13;
            hint.Margin = new Thickness(14, 8, 14, 8);
            hint.TextWrapping = TextWrapping.Wrap;
            hint.Text = "Seret sudut / sisi untuk mengambil area dokumennya saja. Seret di dalam bingkai untuk menggeser seluruhnya.";
            var top = new Border { Background = new SolidColorBrush(Color.FromRgb(0x1E, 0x29, 0x3B)), Child = hint };
            DockPanel.SetDock(top, Dock.Top);
            root.Children.Add(top);

            // bottom: edit bar / done bar (only one visible)
            var bottom = new Grid();
            editBar.Background = new SolidColorBrush(Color.FromRgb(0x1E, 0x29, 0x3B));
            editBar.Child = BuildEditBar();
            doneBar.Background = new SolidColorBrush(Color.FromRgb(0x1E, 0x29, 0x3B));
            doneBar.Child = BuildDoneBar();
            doneBar.Visibility = Visibility.Collapsed;
            bottom.Children.Add(editBar);
            bottom.Children.Add(doneBar);
            DockPanel.SetDock(bottom, Dock.Bottom);
            root.Children.Add(bottom);

            // stage
            var stage = new Grid();
            stage.Children.Add(crop);
            emptyMsg.Foreground = Brushes.Gainsboro;
            emptyMsg.FontSize = 15;
            emptyMsg.TextAlignment = TextAlignment.Center;
            emptyMsg.HorizontalAlignment = HorizontalAlignment.Center;
            emptyMsg.VerticalAlignment = VerticalAlignment.Center;
            emptyMsg.IsHitTestVisible = false;
            emptyMsg.Text = "Pilih foto dokumen / partitur (bisa banyak sekaligus),\natau seret file foto ke sini.";
            stage.Children.Add(emptyMsg);
            stage.Children.Add(busy);
            root.Children.Add(stage);

            Content = root;
            SetEditEnabled(false);
        }

        Panel BuildEditBar()
        {
            var row = new WrapPanel { Margin = new Thickness(10, 8, 10, 8) };
            Button B(Geometry icon, string text, Style style, Action act, string tip, bool needsImage)
            {
                var b = Theme.IconBtn(icon, text, style, act, tip);
                b.Margin = new Thickness(0, 2, 8, 2);
                if (needsImage) editButtons.Add(b);
                row.Children.Add(b);
                return b;
            }
            B(Icons.Camera, "Pilih foto…", Theme.BtnSoftNeutral, PickPhotos, "Pilih foto dokumen dari komputer", false);
            B(Icons.Rotate, "Putar 90°", Theme.BtnSoftNeutral, Rotate90, "Putar foto searah jarum jam", true);
            B(Icons.SelectAll, "Penuh", Theme.BtnSoftNeutral, () => crop.SelectFull(), "Pilih seluruh foto (tanpa potong)", true);
            B(Icons.Check, "Simpan", Theme.BtnSuccess, SaveCropped, "Potong & simpan ke folder Camera Roll", true);
            return row;
        }

        Panel BuildDoneBar()
        {
            var row = new WrapPanel { Margin = new Thickness(10, 8, 10, 8) };
            doneText.Foreground = Brushes.White;
            doneText.FontWeight = FontWeights.SemiBold;
            doneText.VerticalAlignment = VerticalAlignment.Center;
            doneText.Margin = new Thickness(4, 0, 16, 0);
            row.Children.Add(doneText);

            Button B(Geometry icon, string text, Style style, Action act)
            {
                var b = Theme.IconBtn(icon, text, style, act);
                b.Margin = new Thickness(0, 2, 8, 2);
                row.Children.Add(b);
                return b;
            }
            openBtn = B(Icons.Play, "Buka dokumen", Theme.BtnSuccess, OpenSaved);
            addAlbumBtn = B(Icons.Album, "Masukkan ke album…", Theme.BtnSoftNeutral, ShowAlbumMenu);
            nextBtn = B(Icons.Camera, "Foto berikutnya", Theme.BtnPrimary, NextPhoto);
            B(Icons.Close, "Selesai", Theme.BtnSoftNeutral, () => main.Back());
            return row;
        }

        void SetEditEnabled(bool hasImage)
        {
            foreach (var b in editButtons) b.IsEnabled = hasImage && !saving && !loading;
        }

        public void OnResume() { }

        // ------------------------------------------------------------------ picking / loading

        /// <summary>Called right after navigation: opens the photo picker straight away.</summary>
        public void Begin()
        {
            PickPhotos();
            if (working == null && pending.Count == 0 && !loading) main.Back();
        }

        void PickPhotos()
        {
            if (saving) return;
            var dlg = new Microsoft.Win32.OpenFileDialog
            {
                Title = "Pilih foto dokumen / partitur",
                Multiselect = true,
                Filter = "Foto (*.jpg;*.jpeg;*.png;*.bmp;*.tif;*.tiff;*.webp;*.heic)|*.jpg;*.jpeg;*.jpe;*.jfif;*.png;*.bmp;*.tif;*.tiff;*.webp;*.heic;*.heif|Semua file (*.*)|*.*"
            };
            string pics = Environment.GetFolderPath(Environment.SpecialFolder.MyPictures);
            string last = Settings.Data.LastPhotoFolder;
            if (!string.IsNullOrEmpty(last) && Directory.Exists(last)) dlg.InitialDirectory = last;
            else if (Directory.Exists(pics)) dlg.InitialDirectory = pics;
            if (dlg.ShowDialog(main) != true) return;
            if (dlg.FileNames.Length > 0)
            {
                try
                {
                    Settings.Data.LastPhotoFolder = Path.GetDirectoryName(dlg.FileNames[0]);
                    Settings.Save();
                }
                catch { }
            }
            EnqueueFiles(dlg.FileNames);
        }

        void EnqueueFiles(IEnumerable<string> files)
        {
            if (saving) return;
            var ok = files.Where(f => File.Exists(f) && MediaItem.KindOf(f) == Kinds.Image).ToList();
            if (ok.Count == 0)
            {
                main.ShowToast("Tidak ada file gambar yang valid");
                return;
            }
            pending.Clear();
            foreach (var f in ok) pending.Enqueue(f);
            batchTotal = ok.Count;
            batchIndex = 0;
            ShowEdit();
            LoadNext();
        }

        async void LoadNext()
        {
            if (pending.Count == 0) return;
            string path = pending.Dequeue();
            batchIndex++;
            loading = true;
            busy.Visibility = Visibility.Visible;
            SetEditEnabled(working != null);
            bool retry = false;
            try
            {
                var bmp = await Task.Run(() => ImageLoader.LoadLimited(path, MaxLoadEdge));
                if (released) return;
                working = bmp;
                currentName = Path.GetFileName(path);
                crop.SetBitmap(bmp);
                emptyMsg.Visibility = Visibility.Collapsed;
                UpdateHint();
            }
            catch (Exception ex)
            {
                if (released) return;
                main.ShowToast("Tidak bisa membuka foto: " + ex.Message);
                retry = pending.Count > 0;
            }
            finally
            {
                loading = false;
                if (!released)
                {
                    busy.Visibility = Visibility.Collapsed;
                    SetEditEnabled(working != null);
                }
            }
            if (retry && !released) LoadNext();
        }

        void UpdateHint()
        {
            string prefix = batchTotal > 1 ? "Foto " + batchIndex + " dari " + batchTotal + " – " : "";
            hint.Text = prefix + currentName + ".  Seret sudut / sisi untuk mengambil area dokumennya saja; seret di dalam bingkai untuk menggeser.";
        }

        void ShowEdit()
        {
            doneBar.Visibility = Visibility.Collapsed;
            editBar.Visibility = Visibility.Visible;
        }

        void Rotate90()
        {
            if (working == null || saving || loading) return;
            var t = new TransformedBitmap(working, new RotateTransform(90));
            t.Freeze();
            working = t;
            crop.SetBitmap(t);
        }

        // ------------------------------------------------------------------ saving

        async void SaveCropped()
        {
            if (working == null || saving || loading) return;
            var src = working;
            var corners = crop.GetCorners();
            saving = true;
            busy.Visibility = Visibility.Visible;
            SetEditEnabled(true);
            try
            {
                var item = await Task.Run(() =>
                {
                    var cropped = DocumentCropper.Crop(src, corners, 4096);
                    return SaveJpeg(cropped);
                });
                if (released) return;
                saved = item;
                OnSaved();
            }
            catch (Exception ex)
            {
                if (!released) main.ShowToast("Gagal menyimpan foto: " + ex.Message);
            }
            finally
            {
                saving = false;
                if (!released)
                {
                    busy.Visibility = Visibility.Collapsed;
                    SetEditEnabled(working != null);
                }
            }
        }

        static MediaItem SaveJpeg(BitmapSource bmp)
        {
            string stamp = DateTime.Now.ToString("yyyyMMdd_HHmmss");
            string pics = Environment.GetFolderPath(Environment.SpecialFolder.MyPictures);
            string[] dirs =
            {
                Path.Combine(pics, "Camera Roll"),
                Path.Combine(pics, "DocumentSlider")
            };
            Exception last = null;
            foreach (string dir in dirs)
            {
                try
                {
                    Directory.CreateDirectory(dir);
                    string file = Path.Combine(dir, "DOC_" + stamp + ".jpg");
                    int n = 1;
                    while (File.Exists(file)) file = Path.Combine(dir, "DOC_" + stamp + "_" + n++ + ".jpg");
                    var enc = new JpegBitmapEncoder { QualityLevel = 92 };
                    enc.Frames.Add(BitmapFrame.Create(bmp));
                    using (var fs = new FileStream(file, FileMode.CreateNew, FileAccess.Write))
                        enc.Save(fs);
                    return MediaItem.FromPath(file, Kinds.Image);
                }
                catch (Exception ex) { last = ex; }
            }
            throw last ?? new IOException("Tidak bisa menulis file");
        }

        void OnSaved()
        {
            string folder = Path.GetFileName(saved.Folder);
            if (album != null)
            {
                AlbumStore.Instance.Add(album, new[] { saved });
                doneText.Text = "Tersimpan di " + folder + " & ditambahkan ke \"" + album.Name + "\" (" + saved.Name + ")";
                addAlbumBtn.Visibility = Visibility.Collapsed;
                main.ShowToast("Ditambahkan ke \"" + album.Name + "\"");
            }
            else
            {
                doneText.Text = "Tersimpan di " + folder + " (" + saved.Name + ")";
                addAlbumBtn.Visibility = Visibility.Visible;
            }
            Theme.SetIconBtn(nextBtn, Icons.Camera, pending.Count > 0 ? "Foto berikutnya (" + pending.Count + ")" : "Foto lain…");
            editBar.Visibility = Visibility.Collapsed;
            doneBar.Visibility = Visibility.Visible;
        }

        void NextPhoto()
        {
            ShowEdit();
            if (pending.Count > 0) LoadNext();
            else PickPhotos();
        }

        void OpenSaved()
        {
            if (saved == null) return;
            new ViewerWindow(new List<MediaItem> { saved }, 0) { Owner = main }.Show();
        }

        void ShowAlbumMenu()
        {
            if (saved == null) return;
            var m = new ContextMenu { PlacementTarget = addAlbumBtn, Placement = PlacementMode.Top };
            foreach (var a in AlbumStore.Instance.Albums)
            {
                var target = a;
                var mi = new MenuItem { Header = a.Name, Icon = Icons.Make(Icons.Folder, 14, Theme.Purple) };
                mi.Click += (s, e) => AddSavedTo(target);
                m.Items.Add(mi);
            }
            if (AlbumStore.Instance.Albums.Count > 0) m.Items.Add(new Separator());
            var create = new MenuItem { Header = "Album baru…", Icon = Icons.Make(Icons.Add, 14, Theme.Primary) };
            create.Click += (s, e) =>
            {
                string name = Prompt.Ask(main, "Album baru", "Nama album:");
                if (string.IsNullOrWhiteSpace(name)) return;
                AddSavedTo(AlbumStore.Instance.Create(name.Trim()));
            };
            m.Items.Add(create);
            m.IsOpen = true;
        }

        void AddSavedTo(Album a)
        {
            int n = AlbumStore.Instance.Add(a, new[] { saved });
            main.ShowToast(n > 0 ? "Ditambahkan ke \"" + a.Name + "\"" : "Sudah ada di \"" + a.Name + "\"");
            doneText.Text = "Tersimpan & masuk album \"" + a.Name + "\" (" + saved.Name + ")";
            addAlbumBtn.Visibility = Visibility.Collapsed;
        }
    }
}
