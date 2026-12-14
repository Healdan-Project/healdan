// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Runtime.InteropServices;

namespace Healdan.Helper.Platform;

/// <summary>
/// The few AppKit calls the helper makes, through the Objective-C runtime, so the build needs no Xcode toolchain. A
/// window that opens takes the focus (<c>activateIgnoringOtherApps:</c>), and once the last one closes the focus goes
/// back to the app the user was in (<c>[NSApp hide:nil]</c>), as the trial did (spec §5.1). While a window is open the
/// helper is in the Dock and ⌘Tab (<see cref="ShowInDock"/>, #143). Main thread only, which is Avalonia's UI thread on
/// macOS; elsewhere these do nothing.
/// </summary>
internal static class MacPlatform
{
    private const string ObjC = "/usr/lib/libobjc.A.dylib";

    /// <summary><c>NSApplicationActivationPolicyRegular</c> and <c>…Accessory</c>.</summary>
    private const nint Regular = 0, Accessory = 1;

    private static readonly Lazy<string?> Bundle = new(ReadBundlePath);

    /// <summary>Brings the helper to the front as a window opens.</summary>
    public static void Activate()
    {
        if (OperatingSystem.IsMacOS())
            Send(SharedApplication(), Selector("activateIgnoringOtherApps:"), 1);
    }

    /// <summary>
    /// A regular app while one of the helper's windows is open, in the Dock and ⌘Tab with its app menu, so a window that
    /// went behind another app's can be found again (#143); an accessory, in the menu bar only, once the last one has
    /// closed, as the bundle's <c>LSUIElement</c> starts it.
    /// </summary>
    public static void ShowInDock(bool show)
    {
        if (OperatingSystem.IsMacOS())
            Send(SharedApplication(), Selector("setActivationPolicy:"), show ? Regular : Accessory);
    }

    /// <summary>Hands the focus back to the app the user was in, once the helper's last window has closed.</summary>
    public static void GiveBackFocus()
    {
        if (OperatingSystem.IsMacOS())
            Send(SharedApplication(), Selector("hide:"), IntPtr.Zero);
    }

    /// <summary>
    /// The helper runs from an app bundle with an identifier, as the package installs it, rather than as a bare
    /// executable (<c>dotnet run</c>). Some frameworks, notifications among them, throw without one.
    /// </summary>
    public static bool InAppBundle => BundlePath is not null;

    /// <summary>The app bundle's path, such as <c>/Applications/Healdan Helper.app</c>; null outside one.</summary>
    public static string? BundlePath => OperatingSystem.IsMacOS() ? Bundle.Value : null;

    /// <summary>
    /// A display is on to draw on. Avalonia can't start without one (Task 16: CVReturn -6661, while the display
    /// sleeps), so <see cref="Program"/> waits for one. Elsewhere, and if CoreGraphics can't say, it's taken as on.
    /// </summary>
    public static bool HasActiveDisplay()
    {
        if (!OperatingSystem.IsMacOS())
            return true;
        try
        {
            return CGGetActiveDisplayList(0, IntPtr.Zero, out var count) != 0 || count > 0;
        }
        catch (Exception e) when (e is DllNotFoundException or EntryPointNotFoundException)
        {
            return true;
        }
    }

    /// <summary>An <c>NSError</c>'s description, as macOS gives it, or null for none.</summary>
    public static string? ErrorText(IntPtr error)
    {
        if (error == IntPtr.Zero)
            return null;
        var text = Send(Send(error, Selector("localizedDescription")), Selector("UTF8String"));
        return text == IntPtr.Zero ? null : Marshal.PtrToStringUTF8(text);
    }

    /// <summary>
    /// A <c>WKWebView</c>'s address as it is now (<c>[[webView URL] absoluteString]</c>), or null for none. Every page's
    /// window (<c>HelperPageWindow</c>) reads it as a message arrives: Avalonia's <c>NativeWebView.Source</c> follows only
    /// finished loads, and the page speaks while it's still loading.
    /// </summary>
    public static Uri? WebViewAddress(IntPtr webView)
    {
        if (!OperatingSystem.IsMacOS() || webView == IntPtr.Zero)
            return null;
        var pool = objc_autoreleasePoolPush();
        try
        {
            var url = Send(webView, Selector("URL"));
            var text = url == IntPtr.Zero ? IntPtr.Zero : Send(url, Selector("absoluteString"));
            var utf8 = text == IntPtr.Zero ? IntPtr.Zero : Send(text, Selector("UTF8String"));
            return utf8 != IntPtr.Zero && Uri.TryCreate(Marshal.PtrToStringUTF8(utf8), UriKind.Absolute, out var address) ? address : null;
        }
        finally
        {
            objc_autoreleasePoolPop(pool);
        }
    }

    public static IntPtr Class(string name) => objc_getClass(name);

    public static IntPtr Selector(string name) => sel_registerName(name);

    /// <summary>An <c>NSString</c> the caller releases.</summary>
    public static IntPtr NewString(string text)
    {
        var utf8 = Marshal.StringToCoTaskMemUTF8(text);
        try
        {
            return Send(Send(Class("NSString"), Selector("alloc")), Selector("initWithUTF8String:"), utf8);
        }
        finally
        {
            Marshal.FreeCoTaskMem(utf8);
        }
    }

    public static void Release(IntPtr instance)
    {
        if (instance != IntPtr.Zero)
            Send(instance, Selector("release"));
    }

    private static IntPtr SharedApplication() => Send(Class("NSApplication"), Selector("sharedApplication"));

    private static string? ReadBundlePath()
    {
        var pool = objc_autoreleasePoolPush();
        try
        {
            var bundle = Send(Class("NSBundle"), Selector("mainBundle"));
            if (bundle == IntPtr.Zero || Send(bundle, Selector("bundleIdentifier")) == IntPtr.Zero)
                return null;
            var path = Send(bundle, Selector("bundlePath"));
            var text = path == IntPtr.Zero ? null : Marshal.PtrToStringUTF8(Send(path, Selector("UTF8String")));
            return text is not null && text.EndsWith(".app", StringComparison.Ordinal) ? text : null;
        }
        finally
        {
            objc_autoreleasePoolPop(pool);
        }
    }

    // objc_msgSend takes the method's own arguments; each shape the helper calls has its overload. Integers and BOOLs
    // go in the same registers as pointers on arm64 and x64.

    [DllImport(ObjC, EntryPoint = "objc_msgSend")]
    public static extern IntPtr Send(IntPtr receiver, IntPtr selector);

    [DllImport(ObjC, EntryPoint = "objc_msgSend")]
    public static extern IntPtr Send(IntPtr receiver, IntPtr selector, IntPtr a);

    [DllImport(ObjC, EntryPoint = "objc_msgSend")]
    public static extern IntPtr Send(IntPtr receiver, IntPtr selector, IntPtr a, IntPtr b);

    [DllImport(ObjC, EntryPoint = "objc_msgSend")]
    public static extern IntPtr Send(IntPtr receiver, IntPtr selector, IntPtr a, IntPtr b, IntPtr c);

    [DllImport(ObjC)]
    public static extern IntPtr objc_autoreleasePoolPush();

    [DllImport(ObjC)]
    public static extern void objc_autoreleasePoolPop(IntPtr pool);

    [DllImport(ObjC)]
    private static extern IntPtr objc_getClass([MarshalAs(UnmanagedType.LPUTF8Str)] string name);

    [DllImport(ObjC)]
    private static extern IntPtr sel_registerName([MarshalAs(UnmanagedType.LPUTF8Str)] string name);

    /// <summary>With no list, the number of active displays; 0 is <c>kCGErrorSuccess</c>.</summary>
    [DllImport("/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics")]
    private static extern int CGGetActiveDisplayList(uint maxDisplays, IntPtr activeDisplays, out uint displayCount);
}
