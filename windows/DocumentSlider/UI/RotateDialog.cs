using System;
using System.Collections.Generic;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;

namespace DocumentSlider
{
    /// <summary>
    /// Preview dialog that lets the user rotate an image or PDF in 90° clockwise steps
    /// and save the rotation permanently to disk on Done.
    /// </summary>
    public static class RotateDialog
    {
        public static bool Show(Window owner, IList<MediaItem> rawTargets, int pageOrAll, Func<Task> beforeWrite = null)
        {
            if (rawTargets == null || rawTargets.Count == 0) return false;
            var targets = new List<MediaItem>();
            var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            foreach (var it in rawTargets)
            {
                if (MediaRotator.CanRotate(it) && seen.Add(it.Path))
                    targets.Add(it);
            }
            if (targets.Count == 0)
            {
                MessageBox.Show(owner, "Dokumen yang dipilih tidak dapat diputar (Word tidak didukung).", "Putar Dokumen",
                    MessageBoxButton.OK, MessageBoxImage.Information);
                return false;
            }

            bool saved = false;
            int angle = 0;

            var win = new Window
            {
                Title = "Putar Dokumen",
                Width = 620,
                Height = 560,
                MinWidth = 460,
                MinHeight = 420,
                WindowStartupLocation = WindowStartupLocation.CenterOwner,
                Owner = owner,
                Background = BrushFrom("#111827"),
                ShowInTaskbar = false
            };

            var root = new DockPanel { LastChildFill = true };

            // ---- top header bar
            var topBar = new DockPanel
            {
                Background = Theme.DarkBar,
                LastChildFill = true,
                Height = 48
            };
            var anglePill = new Border
            {
                Background = Theme.Primary,
                CornerRadius = new CornerRadius(12),
                Padding = new Thickness(12, 4, 12, 4),
                Margin = new Thickness(12, 0, 14, 0),
                VerticalAlignment = VerticalAlignment.Center
            };
            var angleLabel = new TextBlock
            {
                Text = "0°",
                Foreground = Brushes.White,
                FontWeight = FontWeights.Bold,
                FontSize = 13
            };
            anglePill.Child = angleLabel;
            DockPanel.SetDock(anglePill, Dock.Right);
            topBar.Children.Add(anglePill);

            var titleStack = new StackPanel { Margin = new Thickness(14, 0, 8, 0), VerticalAlignment = VerticalAlignment.Center };
            string headText = targets.Count == 1 ? targets[0].Name : targets.Count + " file dipilih";
            string subText = "Pratinjau perubahan permanen ke disk";
            if (targets.Count == 1 && targets[0].Kind == Kinds.Pdf)
                subText = pageOrAll >= 0 ? "Halaman " + (pageOrAll + 1) + " • permanen ke file PDF" : "Semua halaman • permanen ke file PDF";
            else if (targets.Count > 1)
                subText = "Rotasi akan diterapkan ke " + targets.Count + " file di disk";

            titleStack.Children.Add(new TextBlock
            {
                Text = headText,
                Foreground = Brushes.White,
                FontWeight = FontWeights.SemiBold,
                FontSize = 14,
                TextTrimming = TextTrimming.CharacterEllipsis
            });
            titleStack.Children.Add(new TextBlock
            {
                Text = subText,
                Foreground = BrushFrom("#9CA3AF"),
                FontSize = 11.5
            });
            topBar.Children.Add(titleStack);
            DockPanel.SetDock(topBar, Dock.Top);
            root.Children.Add(topBar);

            // ---- bottom action bar
            var botWrap = new Border
            {
                Background = Theme.DarkBar,
                Padding = new Thickness(14, 10, 14, 10)
            };
            var botBar = new DockPanel { LastChildFill = true };
            botWrap.Child = botBar;
            var statusText = new TextBlock
            {
                Text = "Klik Putar 90° untuk menyesuaikan arah, lalu Selesai.",
                Foreground = BrushFrom("#9CA3AF"),
                FontSize = 12,
                VerticalAlignment = VerticalAlignment.Center
            };
            var btnRow = new StackPanel { Orientation = Orientation.Horizontal };
            DockPanel.SetDock(btnRow, Dock.Right);

            var rotTransform = new RotateTransform(0);
            Button rotBtn = null, cancelBtn = null, doneBtn = null;
            void StepAngle()
            {
                angle = (angle + 90) % 360;
                angleLabel.Text = angle + "°";
                rotTransform.Angle = angle;
                if (doneBtn != null) doneBtn.IsEnabled = angle != 0;
            }

            rotBtn = Theme.IconBtn(Icons.Rotate, "Putar 90°", Theme.BtnSoftBlue, StepAngle, "Putar searah jarum jam 90° (R)");
            rotBtn.Margin = new Thickness(0, 0, 8, 0);

            cancelBtn = Theme.IconBtn(Icons.Close, "Batal", Theme.BtnSoftNeutral, () =>
            {
                win.DialogResult = false;
            });
            cancelBtn.Margin = new Thickness(0, 0, 8, 0);

            doneBtn = Theme.IconBtn(Icons.Check, "Selesai", Theme.BtnSuccess, async () =>
            {
                if (angle == 0) { win.DialogResult = false; return; }
                rotBtn.IsEnabled = false;
                cancelBtn.IsEnabled = false;
                doneBtn.IsEnabled = false;
                statusText.Text = "Menyimpan perubahan ke disk…";

                var errors = new List<string>();
                try
                {
                    if (beforeWrite != null) await beforeWrite();
                    int done = 0;
                    foreach (var t in targets)
                    {
                        try
                        {
                            await MediaRotator.RotateAsync(t, t.Kind == Kinds.Pdf ? pageOrAll : -1, angle);
                            done++;
                        }
                        catch (Exception ex)
                        {
                            errors.Add(t.Name + ": " + ex.Message);
                        }
                    }

                    if (errors.Count > 0)
                    {
                        MessageBox.Show(win, string.Join("\n", errors), "Sebagian Gagal Diputar",
                            MessageBoxButton.OK, MessageBoxImage.Warning);
                    }
                    saved = done > 0;
                    win.DialogResult = saved;
                }
                catch (Exception ex)
                {
                    MessageBox.Show(win, ex.Message, "Gagal Memutar", MessageBoxButton.OK, MessageBoxImage.Error);
                    rotBtn.IsEnabled = true;
                    cancelBtn.IsEnabled = true;
                    doneBtn.IsEnabled = true;
                    statusText.Text = "Gagal menyimpan.";
                }
            });
            doneBtn.IsEnabled = false;

            btnRow.Children.Add(rotBtn);
            btnRow.Children.Add(cancelBtn);
            btnRow.Children.Add(doneBtn);
            botBar.Children.Add(btnRow);
            botBar.Children.Add(statusText);
            DockPanel.SetDock(botWrap, Dock.Bottom);
            root.Children.Add(botWrap);

            // ---- center preview stage
            var stage = new Grid { Margin = new Thickness(18), ClipToBounds = true };
            var img = new Image
            {
                Stretch = Stretch.Uniform,
                LayoutTransform = rotTransform
            };
            RenderOptions.SetBitmapScalingMode(img, BitmapScalingMode.HighQuality);
            var viewbox = new Viewbox { Stretch = Stretch.Uniform, Child = img };
            var loadingTxt = new TextBlock
            {
                Text = "Memuat pratinjau…",
                Foreground = BrushFrom("#9CA3AF"),
                FontSize = 14,
                HorizontalAlignment = HorizontalAlignment.Center,
                VerticalAlignment = VerticalAlignment.Center
            };
            stage.Children.Add(viewbox);
            stage.Children.Add(loadingTxt);
            root.Children.Add(stage);

            win.KeyDown += (s, e) =>
            {
                if (e.Key == Key.R && rotBtn.IsEnabled) StepAngle();
                else if (e.Key == Key.Escape && cancelBtn.IsEnabled)
                {
                    win.DialogResult = false;
                }
                else if (e.Key == Key.Enter && doneBtn.IsEnabled)
                {
                    doneBtn.RaiseEvent(new RoutedEventArgs(Button.ClickEvent));
                }
            };

            win.Loaded += async (s, e) =>
            {
                try
                {
                    var first = targets[0];
                    if (first.Kind == Kinds.Image)
                    {
                        var bmp = await Task.Run(() => ImageLoader.LoadLimited(first.Path, 1000));
                        img.Source = bmp;
                    }
                    else if (first.Kind == Kinds.Pdf)
                    {
                        var doc = await PdfDoc.OpenAsync(first.Path);
                        if (doc != null && doc.PageCount > 0)
                        {
                            uint pIdx = pageOrAll >= 0 && pageOrAll < (int)doc.PageCount ? (uint)pageOrAll : 0u;
                            img.Source = await PdfDoc.RenderAsync(doc, pIdx, 1000, 1200);
                        }
                    }
                    loadingTxt.Visibility = img.Source != null ? Visibility.Collapsed : Visibility.Visible;
                    if (img.Source == null) loadingTxt.Text = "Pratinjau tidak tersedia.";
                }
                catch
                {
                    loadingTxt.Text = "Pratinjau tidak tersedia.";
                }
            };

            win.Content = root;
            win.ShowDialog();
            return saved;
        }

        static SolidColorBrush BrushFrom(string hex) => (SolidColorBrush)new BrushConverter().ConvertFromString(hex);
    }
}
