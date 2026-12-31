using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Markup;
using System.Windows.Media;
using System.Windows.Shapes;

namespace DocumentSlider
{
    /// <summary>Colours, button styles and icon helpers shared by all screens.</summary>
    public static class Theme
    {
        public static readonly Brush Primary = Frozen(0x00, 0x79, 0x6B);
        public static readonly Brush PrimaryDark = Frozen(0x00, 0x4D, 0x40);
        public static readonly Brush PrimarySoft = Frozen(0xE0, 0xF2, 0xF1);
        public static readonly Brush Blue = Frozen(0x1E, 0x6F, 0xD9);
        public static readonly Brush BlueSoft = Frozen(0xE8, 0xF1, 0xFC);
        public static readonly Brush Amber = Frozen(0xD9, 0x77, 0x06);
        public static readonly Brush AmberSoft = Frozen(0xFE, 0xF3, 0xC7);
        public static readonly Brush Purple = Frozen(0x7C, 0x3A, 0xED);
        public static readonly Brush PurpleSoft = Frozen(0xF3, 0xE8, 0xFF);
        public static readonly Brush Emerald = Frozen(0x05, 0x96, 0x69);
        public static readonly Brush EmeraldSoft = Frozen(0xE6, 0xF7, 0xF1);
        public static readonly Brush Danger = Frozen(0xDC, 0x26, 0x26);
        public static readonly Brush DangerSoft = Frozen(0xFE, 0xE2, 0xE2);
        public static readonly Brush Accent = Frozen(0xF5, 0x9E, 0x0B);
        public static readonly Brush Surface = Frozen(0xEE, 0xF2, 0xF6);
        public static readonly Brush BorderLight = Frozen(0xD9, 0xE2, 0xEC);
        public static readonly Brush DarkBar = Frozen(0x1E, 0x24, 0x2B);
        public static readonly Brush DarkSubBar = Frozen(0x27, 0x30, 0x3A);
        public static readonly Brush DocBlue = Frozen(0x1E, 0x5F, 0xBF);
        public static readonly Brush PdfRed = Frozen(0xD9, 0x53, 0x4F);

        public static readonly LinearGradientBrush HeaderGradient = MakeHeaderGradient();

        static LinearGradientBrush MakeHeaderGradient()
        {
            var lg = new LinearGradientBrush(
                Color.FromRgb(0x00, 0x79, 0x6B),
                Color.FromRgb(0x00, 0x4D, 0x40),
                new Point(0, 0), new Point(1, 0));
            lg.Freeze();
            return lg;
        }

        static Brush Frozen(byte r, byte g, byte b)
        {
            var br = new SolidColorBrush(Color.FromRgb(r, g, b));
            br.Freeze();
            return br;
        }

        const string Ns = "xmlns=\"http://schemas.microsoft.com/winfx/2006/xaml/presentation\" xmlns:x=\"http://schemas.microsoft.com/winfx/2006/xaml\"";

        static Style ButtonStyle(string bg, string fg, string hover, string border = "Transparent", string pad = "11,6", string disabledOpacity = "0.42")
        {
            return (Style)XamlReader.Parse(
                "<Style TargetType=\"Button\" " + Ns + ">" +
                "<Setter Property=\"Foreground\" Value=\"" + fg + "\"/><Setter Property=\"Background\" Value=\"" + bg + "\"/>" +
                "<Setter Property=\"BorderBrush\" Value=\"" + border + "\"/><Setter Property=\"BorderThickness\" Value=\"1\"/>" +
                "<Setter Property=\"Padding\" Value=\"" + pad + "\"/><Setter Property=\"Margin\" Value=\"2,2,3,2\"/>" +
                "<Setter Property=\"FontSize\" Value=\"13\"/><Setter Property=\"FontWeight\" Value=\"SemiBold\"/>" +
                "<Setter Property=\"Cursor\" Value=\"Hand\"/>" +
                "<Setter Property=\"Template\"><Setter.Value><ControlTemplate TargetType=\"Button\">" +
                "<Border x:Name=\"b\" Background=\"{TemplateBinding Background}\" BorderBrush=\"{TemplateBinding BorderBrush}\" " +
                "BorderThickness=\"{TemplateBinding BorderThickness}\" CornerRadius=\"6\" Padding=\"{TemplateBinding Padding}\">" +
                "<ContentPresenter HorizontalAlignment=\"{TemplateBinding HorizontalContentAlignment}\" VerticalAlignment=\"Center\"/></Border>" +
                "<ControlTemplate.Triggers>" +
                "<Trigger Property=\"IsMouseOver\" Value=\"True\"><Setter TargetName=\"b\" Property=\"Background\" Value=\"" + hover + "\"/></Trigger>" +
                "<Trigger Property=\"IsEnabled\" Value=\"False\"><Setter Property=\"Opacity\" Value=\"" + disabledOpacity + "\"/></Trigger>" +
                "</ControlTemplate.Triggers></ControlTemplate></Setter.Value></Setter></Style>");
        }

        /// <summary>Buttons on dark bars (white text).</summary>
        public static readonly Style OnDark = ButtonStyle("Transparent", "White", "#33FFFFFF");
        public static readonly Style OnDarkPrimary = ButtonStyle("#059669", "White", "#047857");
        public static readonly Style OnDarkDanger = ButtonStyle("#991B1B", "White", "#B91C1C");

        /// <summary>Buttons on light bars.</summary>
        public static readonly Style OnLight = ButtonStyle("Transparent", "#00695C", "#1600796B");

        /// <summary>Vibrant semantic button styles.</summary>
        public static readonly Style BtnPrimary = ButtonStyle("#00796B", "White", "#005F56");
        public static readonly Style BtnSuccess = ButtonStyle("#059669", "White", "#047857");
        public static readonly Style BtnSoftTeal = ButtonStyle("#E0F2F1", "#00695C", "#C5EAE6", "#B2DFDB");
        public static readonly Style BtnSoftBlue = ButtonStyle("#E8F1FC", "#1E6FD9", "#D3E4FA", "#C5DCFA");
        public static readonly Style BtnSoftAmber = ButtonStyle("#FEF3C7", "#B45309", "#FDE68A", "#FCD34D");
        public static readonly Style BtnSoftPurple = ButtonStyle("#F3E8FF", "#7C3AED", "#E9D5FF", "#D8B4FE");
        public static readonly Style BtnPurple = ButtonStyle("#7C3AED", "White", "#6D28D9");
        public static readonly Style BtnSoftDanger = ButtonStyle("#FEE2E2", "#DC2626", "#FECACA", "#FCA5A5");
        public static readonly Style BtnSoftNeutral = ButtonStyle("#EDF1F5", "#334155", "#DCE4EC", "#CBD5E1");

        public static Button Btn(string text, Style style, Action click, string tip = null)
        {
            var b = new Button { Content = text, Style = style };
            if (tip != null) b.ToolTip = tip;
            b.Click += (s, e) => click();
            return b;
        }

        public static object IconContent(Geometry icon, string text, double iconSize = 15)
        {
            if (icon == null) return text ?? "";
            var p = Icons.Make(icon, iconSize);
            if (string.IsNullOrEmpty(text)) return p;
            var sp = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
            p.Margin = new Thickness(0, 0, 6, 0);
            sp.Children.Add(p);
            sp.Children.Add(new TextBlock { Text = text, VerticalAlignment = VerticalAlignment.Center });
            return sp;
        }

        public static Button IconBtn(Geometry icon, string text, Style style, Action click, string tip = null, double iconSize = 15)
        {
            var b = new Button { Content = IconContent(icon, text, iconSize), Style = style };
            if (tip != null) b.ToolTip = tip;
            b.Click += (s, e) => click();
            return b;
        }

        public static void SetIconBtn(Button btn, Geometry icon, string text, double iconSize = 15)
        {
            if (btn == null) return;
            btn.Content = IconContent(icon, text, iconSize);
        }

        public static Border IconBadge(Geometry icon, Brush bg, Brush fg, double boxSize = 44, double iconSize = 22)
        {
            return new Border
            {
                Width = boxSize,
                Height = boxSize,
                CornerRadius = new CornerRadius(10),
                Background = bg,
                VerticalAlignment = VerticalAlignment.Center,
                Child = Icons.Make(icon, iconSize, fg)
            };
        }

        public static T FindAncestor<T>(DependencyObject d) where T : DependencyObject
        {
            while (d != null)
            {
                if (d is T t) return t;
                d = d is Visual || d is System.Windows.Media.Media3D.Visual3D ? VisualTreeHelper.GetParent(d) : LogicalTreeHelper.GetParent(d);
            }
            return null;
        }

        public static T FindDescendant<T>(DependencyObject root) where T : DependencyObject
        {
            if (root == null) return null;
            int n = VisualTreeHelper.GetChildrenCount(root);
            for (int i = 0; i < n; i++)
            {
                var c = VisualTreeHelper.GetChild(root, i);
                if (c is T t) return t;
                var r = FindDescendant<T>(c);
                if (r != null) return r;
            }
            return null;
        }
    }

    /// <summary>Tiny modal text prompt.</summary>
    public static class Prompt
    {
        public static string Ask(Window owner, string title, string label, string initial = "")
        {
            string result = null;
            var win = new Window
            {
                Title = title,
                Owner = owner,
                WindowStartupLocation = WindowStartupLocation.CenterOwner,
                SizeToContent = SizeToContent.WidthAndHeight,
                ResizeMode = ResizeMode.NoResize,
                ShowInTaskbar = false,
                MinWidth = 360,
                Background = Theme.Surface
            };
            var box = new TextBox { Text = initial, Margin = new Thickness(0, 6, 0, 14), Padding = new Thickness(6, 5, 6, 5) };
            var ok = Theme.IconBtn(Icons.Check, "OK", Theme.BtnPrimary, () => { result = box.Text; win.DialogResult = true; });
            ok.IsDefault = true;
            ok.MinWidth = 88;
            var cancel = Theme.IconBtn(Icons.Close, "Batal", Theme.BtnSoftNeutral, () => { win.DialogResult = false; });
            cancel.IsCancel = true;
            cancel.MinWidth = 88;
            var buttons = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right };
            buttons.Children.Add(ok);
            buttons.Children.Add(cancel);
            var panel = new StackPanel { Margin = new Thickness(18) };
            panel.Children.Add(new TextBlock { Text = label, FontWeight = FontWeights.SemiBold, Foreground = Brushes.Black });
            panel.Children.Add(box);
            panel.Children.Add(buttons);
            win.Content = panel;
            win.Loaded += (s, e) => { box.Focus(); box.SelectAll(); };
            return win.ShowDialog() == true ? result : null;
        }
    }

    /// <summary>Modal picker to add selected media items to an existing or newly created album.</summary>
    public static class AlbumPickerDialog
    {
        public static Album Ask(Window owner, int itemCount)
        {
            Album picked = null;
            var albums = AlbumStore.Instance.Albums;
            var win = new Window
            {
                Title = "Tambahkan " + itemCount + " item ke album",
                Owner = owner,
                WindowStartupLocation = WindowStartupLocation.CenterOwner,
                Width = 380,
                Height = 420,
                ResizeMode = ResizeMode.NoResize,
                ShowInTaskbar = false,
                Background = Theme.Surface
            };
            var root = new DockPanel { Margin = new Thickness(14) };

            var newBtn = Theme.IconBtn(Icons.Add, "Album baru…", Theme.BtnPrimary, () =>
            {
                string name = Prompt.Ask(win, "Album baru", "Nama album:");
                if (string.IsNullOrWhiteSpace(name)) return;
                picked = AlbumStore.Instance.Create(name.Trim());
                win.DialogResult = true;
            });
            newBtn.HorizontalContentAlignment = HorizontalAlignment.Center;
            DockPanel.SetDock(newBtn, Dock.Top);
            root.Children.Add(newBtn);

            var cancel = Theme.IconBtn(Icons.Close, "Batal", Theme.BtnSoftNeutral, () => { win.DialogResult = false; });
            cancel.IsCancel = true;
            cancel.HorizontalAlignment = HorizontalAlignment.Right;
            cancel.Margin = new Thickness(0, 10, 0, 0);
            DockPanel.SetDock(cancel, Dock.Bottom);
            root.Children.Add(cancel);

            var lb = new ListBox
            {
                Margin = new Thickness(0, 10, 0, 0),
                BorderBrush = Theme.BorderLight,
                BorderThickness = new Thickness(1),
                Background = Brushes.White
            };
            foreach (var a in albums)
            {
                lb.Items.Add(new ListBoxItem
                {
                    Tag = a,
                    Content = a.Name + "  (" + a.Items.Count + ")",
                    Padding = new Thickness(10, 8, 10, 8),
                    FontSize = 13.5,
                    Cursor = System.Windows.Input.Cursors.Hand
                });
            }
            lb.MouseDoubleClick += (s, e) =>
            {
                if (lb.SelectedItem is ListBoxItem li && li.Tag is Album a)
                {
                    picked = a;
                    win.DialogResult = true;
                }
            };
            lb.SelectionChanged += (s, e) =>
            {
                if (lb.SelectedItem is ListBoxItem li && li.Tag is Album a)
                {
                    picked = a;
                    win.DialogResult = true;
                }
            };
            root.Children.Add(lb);
            win.Content = root;
            return win.ShowDialog() == true ? picked : null;
        }
    }

    /// <summary>The three colour-coded type check boxes (Gambar / PDF / Dokumen). The choice is remembered.</summary>
    public sealed class FilterBar : StackPanel
    {
        readonly CheckBox cImage, cPdf, cDoc;
        public event Action Changed;

        public FilterBar()
        {
            Orientation = Orientation.Horizontal;
            VerticalAlignment = VerticalAlignment.Center;
            int m = Settings.Data.Mask == 0 ? Kinds.All : Settings.Data.Mask;
            cImage = Make("Gambar", (m & Kinds.Image) != 0, Theme.Primary, Theme.PrimarySoft);
            cPdf = Make("PDF", (m & Kinds.Pdf) != 0, Theme.PdfRed, Theme.DangerSoft);
            cDoc = Make("Dokumen (Word)", (m & Kinds.Doc) != 0, Theme.DocBlue, Theme.BlueSoft);
        }

        CheckBox Make(string text, bool on, Brush dotColor, Brush chipBg)
        {
            var row = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
            row.Children.Add(new Ellipse
            {
                Width = 8,
                Height = 8,
                Fill = dotColor,
                Margin = new Thickness(2, 0, 5, 0),
                VerticalAlignment = VerticalAlignment.Center
            });
            row.Children.Add(new TextBlock
            {
                Text = text,
                FontSize = 12.5,
                FontWeight = FontWeights.SemiBold,
                Foreground = dotColor,
                VerticalAlignment = VerticalAlignment.Center
            });

            var c = new CheckBox
            {
                Content = row,
                IsChecked = on,
                VerticalAlignment = VerticalAlignment.Center,
                Cursor = System.Windows.Input.Cursors.Hand
            };
            var chip = new Border
            {
                Background = chipBg,
                CornerRadius = new CornerRadius(12),
                Padding = new Thickness(8, 4, 10, 4),
                Margin = new Thickness(4, 2, 4, 2),
                Child = c
            };
            c.Click += (s, e) =>
            {
                Settings.Data.Mask = Mask;
                Settings.Save();
                Changed?.Invoke();
            };
            Children.Add(chip);
            return c;
        }

        public int Mask => (cImage.IsChecked == true ? Kinds.Image : 0) | (cPdf.IsChecked == true ? Kinds.Pdf : 0)
                           | (cDoc.IsChecked == true ? Kinds.Doc : 0);
    }
}
