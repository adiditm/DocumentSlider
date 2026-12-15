using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Markup;
using System.Windows.Media;

namespace DocumentSlider
{
    /// <summary>Colours, button styles and small UI helpers shared by all screens.</summary>
    public static class Theme
    {
        public static readonly Brush Primary = Frozen(0x00, 0x69, 0x5C);
        public static readonly Brush PrimaryDark = Frozen(0x00, 0x4D, 0x40);
        public static readonly Brush Accent = Frozen(0xFF, 0xB3, 0x00);
        public static readonly Brush Surface = Frozen(0xF2, 0xF3, 0xF5);
        public static readonly Brush DarkBar = Frozen(0x22, 0x22, 0x22);
        public static readonly Brush DocBlue = Frozen(0x1E, 0x5F, 0xBF);
        public static readonly Brush PdfRed = Frozen(0xD9, 0x53, 0x4F);

        static Brush Frozen(byte r, byte g, byte b)
        {
            var br = new SolidColorBrush(Color.FromRgb(r, g, b));
            br.Freeze();
            return br;
        }

        const string Ns = "xmlns=\"http://schemas.microsoft.com/winfx/2006/xaml/presentation\" xmlns:x=\"http://schemas.microsoft.com/winfx/2006/xaml\"";

        static Style ButtonStyle(string fg, string hover, string disabledOpacity = "0.4")
        {
            return (Style)XamlReader.Parse(
                "<Style TargetType=\"Button\" " + Ns + ">" +
                "<Setter Property=\"Foreground\" Value=\"" + fg + "\"/><Setter Property=\"Background\" Value=\"Transparent\"/>" +
                "<Setter Property=\"BorderThickness\" Value=\"0\"/><Setter Property=\"Padding\" Value=\"12,6\"/>" +
                "<Setter Property=\"Margin\" Value=\"2\"/><Setter Property=\"FontSize\" Value=\"14\"/><Setter Property=\"Cursor\" Value=\"Hand\"/>" +
                "<Setter Property=\"Template\"><Setter.Value><ControlTemplate TargetType=\"Button\">" +
                "<Border x:Name=\"b\" Background=\"{TemplateBinding Background}\" CornerRadius=\"4\" Padding=\"{TemplateBinding Padding}\">" +
                "<ContentPresenter HorizontalAlignment=\"{TemplateBinding HorizontalContentAlignment}\" VerticalAlignment=\"Center\"/></Border>" +
                "<ControlTemplate.Triggers>" +
                "<Trigger Property=\"IsMouseOver\" Value=\"True\"><Setter TargetName=\"b\" Property=\"Background\" Value=\"" + hover + "\"/></Trigger>" +
                "<Trigger Property=\"IsEnabled\" Value=\"False\"><Setter Property=\"Opacity\" Value=\"" + disabledOpacity + "\"/></Trigger>" +
                "</ControlTemplate.Triggers></ControlTemplate></Setter.Value></Setter></Style>");
        }

        /// <summary>Buttons on dark / teal bars (white text).</summary>
        public static readonly Style OnDark = ButtonStyle("White", "#33FFFFFF");

        /// <summary>Buttons on light bars.</summary>
        public static readonly Style OnLight = ButtonStyle("#00695C", "#1A00695C");

        public static Button Btn(string text, Style style, Action click, string tip = null)
        {
            var b = new Button { Content = text, Style = style };
            if (tip != null) b.ToolTip = tip;
            b.Click += (s, e) => click();
            return b;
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
                MinWidth = 340
            };
            var box = new TextBox { Text = initial, Margin = new Thickness(0, 6, 0, 12), Padding = new Thickness(4) };
            var ok = new Button { Content = "OK", Width = 80, IsDefault = true, Margin = new Thickness(0, 0, 8, 0), Padding = new Thickness(4) };
            var cancel = new Button { Content = "Batal", Width = 80, IsCancel = true, Padding = new Thickness(4) };
            ok.Click += (s, e) => { result = box.Text; win.DialogResult = true; };
            var buttons = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right };
            buttons.Children.Add(ok);
            buttons.Children.Add(cancel);
            var panel = new StackPanel { Margin = new Thickness(16) };
            panel.Children.Add(new TextBlock { Text = label });
            panel.Children.Add(box);
            panel.Children.Add(buttons);
            win.Content = panel;
            win.Loaded += (s, e) => { box.Focus(); box.SelectAll(); };
            return win.ShowDialog() == true ? result : null;
        }
    }

    /// <summary>The three type check boxes (Gambar / PDF / Dokumen). The choice is remembered.</summary>
    public sealed class FilterBar : StackPanel
    {
        readonly CheckBox cImage, cPdf, cDoc;
        public event Action Changed;

        public FilterBar()
        {
            Orientation = Orientation.Horizontal;
            VerticalAlignment = VerticalAlignment.Center;
            int m = Settings.Data.Mask == 0 ? Kinds.All : Settings.Data.Mask;
            cImage = Make("Gambar", (m & Kinds.Image) != 0);
            cPdf = Make("PDF", (m & Kinds.Pdf) != 0);
            cDoc = Make("Dokumen (Word)", (m & Kinds.Doc) != 0);
        }

        CheckBox Make(string text, bool on)
        {
            var c = new CheckBox { Content = text, IsChecked = on, Margin = new Thickness(8, 0, 8, 0), VerticalAlignment = VerticalAlignment.Center };
            c.Click += (s, e) =>
            {
                Settings.Data.Mask = Mask;
                Settings.Save();
                Changed?.Invoke();
            };
            Children.Add(c);
            return c;
        }

        public int Mask => (cImage.IsChecked == true ? Kinds.Image : 0) | (cPdf.IsChecked == true ? Kinds.Pdf : 0)
                           | (cDoc.IsChecked == true ? Kinds.Doc : 0);
    }
}
