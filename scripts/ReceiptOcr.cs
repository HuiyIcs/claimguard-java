using System;
using Windows.Foundation;
using System.Text;
using Windows.Globalization;
using Windows.Graphics.Imaging;
using Windows.Media.Ocr;
using Windows.Storage.Streams;

public class ReceiptOcr {
    private static T Wait<T>(IAsyncOperation<T> operation) {
        while (operation.Status == AsyncStatus.Started) System.Threading.Thread.Sleep(10);
        return operation.GetResults();
    }
    public static void Main() {
        Console.OutputEncoding = new UTF8Encoding(false);
        var engine = OcrEngine.TryCreateFromLanguage(new Language("zh-Hans-CN"))
            ?? OcrEngine.TryCreateFromUserProfileLanguages();
        if(engine == null) throw new Exception("Missing Windows OCR language pack");
        using(var stream=new InMemoryRandomAccessStream()) {
            using(var input=Console.OpenStandardInput())
            using(var bytes=new System.IO.MemoryStream()) {
                input.CopyTo(bytes);
                using(var writer=new DataWriter(stream)) {
                    writer.WriteBytes(bytes.ToArray());
                    Wait<uint>(writer.StoreAsync());
                    writer.DetachStream();
                }
            }
            stream.Seek(0);
            var decoder=Wait(BitmapDecoder.CreateAsync(stream));
            using(var bitmap=Wait(decoder.GetSoftwareBitmapAsync(BitmapPixelFormat.Bgra8,BitmapAlphaMode.Premultiplied))){
                var result=Wait(engine.RecognizeAsync(bitmap));
                foreach(var line in result.Lines)Console.WriteLine(line.Text);
            }
        }
    }
}
