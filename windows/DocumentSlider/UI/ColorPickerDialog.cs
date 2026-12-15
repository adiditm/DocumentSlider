using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;

namespace DocumentSlider
{
    /// <summary>Simple RGB + Hex custom color picker dialog for annotation pen colors.</summary>
    public static class ColorPickerDialog
    {
        static readonly string[] QuickShades =
        {
            "#FFE53935", "#FFD81B60", "#FF8E24AA", "#FF3949AB", "#FF1E88E5", "#FF00897B",
            "#FF43A047", "#FFC0CA33", "#FFFDD835", "#FFFB8C00", "#FF6D4C41", "#FF111111"
        };

        public static Color? Ask(Window owner, Color initial)
        {
            Color? result = null;
            bool updating = false;

            var win = new Window
            {
                Title = "Pilih Warna Anotasi",
                Owner = owner,
                WindowStartupLocation = WindowStartupLocation.CenterOwner,
                SizeToContent = SizeToContent.WidthAndHeight,
                ResizeMode = ResizeMode.NoResize,
                ShowInTaskbar = false,
                MinWidth = 360,
                Background = new SolidColorBrush(Color.FromRgb(0xF5, 0xF5, 0xF5))
            };

            var preview = new Border
            {
                Height = 44,
                CornerRadius = new CornerRadius(6),
                BorderBrush = Brushes.Gray,
                BorderThickness = new Thickness(1),
                Margin = new Thickness(0, 0, 0, 12),
                Background = new SolidColorBrush(initial)
            };

            var hexBox = new TextBox
            {
                Text = $"#{initial.R:X2}{initial.G:X2}{initial.B:X2}",
                Width = 100,
                Padding = new Thickness(6, 4, 6, 4),
                FontFamily = new FontFamily("Consolas"),
                VerticalContentAlignment = VerticalAlignment.Center
            };

            Slider sR = null, sG = null, sB = null;
            TextBlock vR = null, vG = null, vB = null;

            void SyncFromSliders()
            {
                if (updating) return;
                updating = true;
                byte r = (byte)Math.Round(sR.Value);
                byte g = (byte)Math.Round(sG.Value);
                byte b = (byte)Math.Round(sB.Value);
                vR.Text = r.ToString();
                vG.Text = g.ToString();
                vB.Text = b.ToString();
                preview.Background = new SolidColorBrush(Color.FromRgb(r, g, b));
                hexBox.Text = $"#{r:X2}{g:X2}{b:X2}";
                updating = false;
            }

            void ApplyColor(Color c)
            {
                updating = true;
                sR.Value = c.R;
                sG.Value = c.G;
                sB.Value = c.B;
                vR.Text = c.R.ToString();
                vG.Text = c.G.ToString();
                vB.Text = c.B.ToString();
                preview.Background = new SolidColorBrush(Color.FromRgb(c.R, c.G, c.B));
                hexBox.Text = $"#{c.R:X2}{c.G:X2}{c.B:X2}";
                updating = false;
            }

            DockPanel MakeRow(string label, byte val, out Slider slider, out TextBlock valText)
            {
                var row = new DockPanel { Margin = new Thickness(0, 4, 0, 4) };
                var lbl = new TextBlock { Text = label, Width = 64, VerticalAlignment = VerticalAlignment.Center };
                valText = new TextBlock { Text = val.ToString(), Width = 34, TextAlignment = TextAlignment.Right, VerticalAlignment = VerticalAlignment.Center };
                slider = new Slider { Minimum = 0, Maximum = 255, Value = val, IsSnapToTickEnabled = true, TickFrequency = 1, VerticalAlignment = VerticalAlignment.Center };
                slider.ValueChanged += (s, e) => SyncFromSliders();
                DockPanel.SetDock(lbl, Dock.Left);
                DockPanel.SetDock(valText, Dock.Right);
                row.Children.Add(lbl);
                row.Children.Add(valText);
                row.Children.Add(slider);
                return row;
            }

            var rRow = MakeRow("Merah", initial.R, out sR, out vR);
            var gRow = MakeRow("Hijau", initial.G, out sG, out vG);
            var bRow = MakeRow("Biru", initial.B, out sB, out vB);

            hexBox.TextChanged += (s, e) =>
            {
                if (updating) return;
                string txt = hexBox.Text.Trim();
                if (!txt.StartsWith("#")) txt = "#" + txt;
                if (txt.Length == 7)
                {
                    try
                    {
                        var obj = ColorConverter.ConvertFromString(txt);
                        if (obj is Color c) ApplyColor(c);
                    }
                    catch { }
                }
            };

            var quick = new WrapPanel { Margin = new Thickness(0, 10, 0, 6) };
            foreach (string hx in QuickShades)
            {
                Color qc = AnnotationStore.ParseColor(hx);
                var btn = new Button
                {
                    Width = 22,
                    Height = 22,
                    Margin = new Thickness(0, 0, 5, 5),
                    Background = new SolidColorBrush(qc),
                    BorderBrush = Brushes.Gray,
                    BorderThickness = new Thickness(1),
                    Cursor = Cursors.Hand
                };
                btn.Click += (s, e) => ApplyColor(qc);
                quick.Children.Add(btn);
            }

            var hexRow = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 8, 0, 4) };
            hexRow.Children.Add(new TextBlock { Text = "Hex:", Width = 64, VerticalAlignment = VerticalAlignment.Center });
            hexRow.Children.Add(hexBox);

            var ok = Theme.IconBtn(Icons.Check, "Pakai", Theme.BtnPrimary, () =>
            {
                result = Color.FromRgb((byte)Math.Round(sR.Value), (byte)Math.Round(sG.Value), (byte)Math.Round(sB.Value));
                win.DialogResult = true;
            });
            ok.IsDefault = true;
            ok.MinWidth = 92;
            var cancel = Theme.IconBtn(Icons.Close, "Batal", Theme.BtnSoftNeutral, () => { win.DialogResult = false; });
            cancel.IsCancel = true;
            cancel.MinWidth = 92;
            var btns = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right, Margin = new Thickness(0, 12, 0, 0) };
            btns.Children.Add(ok);
            btns.Children.Add(cancel);

            var root = new StackPanel { Margin = new Thickness(16) };
            root.Children.Add(preview);
            root.Children.Add(rRow);
            root.Children.Add(gRow);
            root.Children.Add(bRow);
            root.Children.Add(hexRow);
            root.Children.Add(quick);
            root.Children.Add(btns);
            win.Content = root;

            return win.ShowDialog() == true ? result : null;
        }
    }
}
