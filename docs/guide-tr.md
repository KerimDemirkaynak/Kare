# Kare 0.4.4

Android 8 ve üstü için çok dilli manga ve webtoon okuyucusu. Standart ve Tesseract paketleri aynı uygulamanın alternatif derlemeleridir. Aynı anda yalnızca biri kurulur. Ayarlar ve eklentiler aynı imzayla yapılan güncellemelerde korunur.

## Çeviri dili

**Daha çok → Ayarlar → Çeviri dili** menüsünden istediğiniz dili seçip **Kaydet** düğmesine dokunun. Kaynak dil sayfada yazan dildir. Bu iki dil farklı olmalıdır. Sistem ayarı cihazın dilini izler. Motor cihaz dilini desteklemiyorsa İngilizce kullanılır. İngilizce çıkışla ilk açılışta kaynak dil Japonca olur.

ML Kit kendi desteklediği dilleri listeler. DeepL için anahtar ve planı girdikten sonra **Çeviri dili · Yenile** düğmesiyle geçerli listeyi alabilirsiniz. Bu istek manga içeriği göndermez. Yapay zekâ servislerinde dil desteği seçilen modele bağlıdır. Harici API anahtarları yalnızca oturum boyunca saklanır. Uygulamayı yeniden başlatınca ML Kit açılır.

İndirme kuyruğunda başka bir dil seçtikten sonra aynı bölümü tekrar çevirebilirsiniz. Her dil ayrı kaydedilir. Eski Türkçe indirmeleri açmak için Türkçeyi seçin.

## Bölüm çevirisi

- Bölümün yanındaki indirme simgesine dokunun. **Bölümü çevir** kutusu ilk açılışta kapalıdır. Kaydetmek istediğiniz klasörü ve bu seçeneği belirleyip **İndir** düğmesine dokunun.
- Daha önce indirilmiş bölümler için **Daha çok → İndirme kuyruğu → Çevir** yolunu kullanın. Otomatik indirmeler kendiliğinden çeviri başlatmaz.
- Önce özgün CBZ kaydedilir. Seçili OCR ve çeviri motorları sayfaları sırayla işler. Webtoon modunda iki sayfanın birleşimi de kontrol edilir. Çevrilmiş sayfalar WebP ile kodlanır. Metin bulunmayan sayfalar aynı dosya biçiminde korunur. Hiçbir sayfada çeviri elde edilemezse ikinci dosya oluşturulmaz.
- Tamamlandığında aynı konuma dil kodunu taşıyan ayrı bir dosya yazılır. Örneğin Türkçe için `-tr.cbz`, Almanca için `-de.cbz` kullanılır. Kuyruktan bölüme dokunarak seçili dildeki sürümü, **Aslı** ile özgün sürümü okuyabilirsiniz. Çevirinin iptali veya başarısız olması önceden tamamlanan orijinal indirmeyi silmez. Uygulama kapanırsa çeviriyi yeniden başlatın. Uzun bölümlerde uygulamayı açık tutun.
- Harici çeviri sağlayıcıları her sayfa için ücretlendirme yapabilir. Harici OCR seçiliyse görseller seçilen sunucuya gider. Yerel PaddleOCR ve ML Kit ile gerekli modeller kurulduktan sonra çeviri cihazda yapılır.

## Cihazda PaddleOCR

**Daha çok → Ayarlar → Cihazda PaddleOCR** ekranından bir modeli indirin veya Kare model ZIP dosyasını açmadan seçin. Kurulum, model dosyalarının boyutunu ve SHA-256 değerini doğrular. İndirme işlemi motoru değiştirmez. Kullanmak için **Yalnız PaddleOCR** veya **ML Kit ile birlikte** düğmesine dokunun. İkinci seçenek iki motorun sonuçlarını birleştirir ve daha fazla pil tüketebilir.

| Metin tanıma | İlk kurulum | Kullanım |
| --- | ---: | --- |
| PP-OCRv5 English Mobile | 17,7 MB | Kaynak dili otomatik olarak İngilizce olur. |
| PP-OCRv6 Small | 31,0 MB | Çok dilli karakter kümesi kullanır. Çeviri ayarlarında kaynak dilini seçin. |
| PP-OCRv6 Small + PP-OCRv5 English | 38,9 MB toplam | İki modeli birlikte kullan düğmesini seçin. Bu seçenek İngilizce içindir. Kare önce v6 ile okur, kararsız kaldığı satırları v5 ile denetler. İki model de kuruluysa yeni dosya indirmez. |

Metni bulmak için ortak PP-OCRv6 Small detektörü kullanılır. İkisi toplam 38,9 MB yer kaplar. Son modeli kaldırdığınızda ortak dosya da silinir. APK içinde ONNX Runtime ve karakter sözlükleri bulunur. Modeller [PaddlePaddle](https://huggingface.co/PaddlePaddle) üzerinden ayrıca alınır. CPU üzerinde çalışır. Uzun sayfalar kısmen örtüşen şeritlere bölünür. Dikey yazılar, süslü fontlar, özel adlar ve kelime aralıklarında hata olabilir.

Yerel OCR görselleri sunucuya göndermez. Çevrimdışı çeviri için Google ML Kit ile kaynak ve hedef dil dosyalarını da önceden indirin. Harici çeviri hizmeti seçildiğinde tanınan metin bu hizmete iletilir.


## Kullanım

- Alt menü tam ekran listenin üzerinde durur. Son satırın tamamını görmek için listenin sonuna kaydırın. Telefonda **Güncel** düğmesi Güncellemeler ekranını açar. Uygulama içi ekran değişimleri doğrudan gerçekleşir. Okuyucudaki sayfa çevirme hareketi korunur.

- İlk açılıştaki beş adımı **Daha çok → Ayarlar → Başlangıç rehberi** üzerinden yeniden açabilirsiniz. Örnek dışındaki ilk okumada otomatik çeviri tercihi sorulur. İngilizce kaynak ve Tesseract paketiyle aynı pencerede iki motoru birlikte çalıştırabilirsiniz.
- **Ayarlar → Görünüm** üzerinden sistem dili, uygulama dili, açık, koyu, AMOLED veya sistem teması, tarih, saat ve göreceli zaman seçilebilir. 70 dil ve bölge seçeneği vardır. Menü çevirileri Mihon’un açık kaynak metinleri, elle düzenlenen ifadeler ve önceden oluşturulan Google Translate çevirilerini kullanır. Arayüz dilini değiştirmek ağ bağlantısı gerektirmez. Nynorsk ve Sarduca için kapsam daha sınırlıdır. Mevcut olmayan karşılıklar İngilizce ya da Türkçe kalır. Uygulama dili ve çeviri dili ayrı ayarlardır.
- Telefon ızgaraları iki veya üç sütunludur. Geniş ekranlarda dört veya altı sütun kullanılır. Okuyucu yön tuşlarını ve sayfa tuşlarını destekler. TV düzeni Android uygulaması içinde geniş ızgara ve odak işaretleri sağlar. Bağımsız Android TV sürümü yoktur. **Ayarlar → Okuyucu** altında ses tuşları, genişliğe sığdırma, çift dokunma ve e-mürekkep seçenekleri bulunur.
- **Göz at → Genel arama** sorguyu kurulu kaynaklara gönderir. Aynı anda en fazla üç eklenti aranır. Her kaynağın ilk sayfasından en fazla sekiz kapak yatay kaydırmayla gösterilir. Kaynak görsel sunmazsa baş harf gösterilir. Kaynak başlığına dokununca tüm sonuçlar açılır. Yıldız, eklentiyi kaynak listesinin başına sabitler. Seri ayrıntısında türe dokununca uygun seçim filtresi uygulanır. Eklenti o filtreyi sağlamazsa tür adıyla arama yapılır.
- Bölüm indirme düğmesi her manuel indirme için konum sorar. Başka bir klasör seçmek otomatik yedek konumunu değiştirmez. İlerleme penceresi kapatılsa da indirme uygulama çalıştığı sürece sürer. **Ayarlar → Gelişmiş → İndirmeleri kontrol et** arşivlerin okunabilirliğini ve boş dosyaları kontrol eder. Her sayfanın görüntü kalitesini ölçmez.
- **Webtoon** modunda çeviri bitişik sayfaların birleşiminde en fazla 520 piksel yüksekliğinde birer şerit alır. İki parçayı okuma genişliğine uyarlar. İki dosyaya taşan bir yazı grubunu tek seferde dizer ve sayfalara geri böler. Düz zeminde, diğer sayfa henüz yüklenmemişse veya yazı iki dosyadan daha uzun bir alana yayılıyorsa kesik yazı kaçabilir. Ek sayfa indirmeleri ve OCR taramaları veri ve pil kullanır.
- Çizgili zemindeki konturlu yazılar için harf şekilleri ayıklanıp büyütülür. Yeterince metin bulunamazsa grup korunur. İngilizce büyük harfli cümleler ML Kit'e iletilmeden önce normalleştirilir. Yabancı sözcük kalıntılarını ve bozuk sayıları yakalayan kontroller tüm çeviri hatalarını tespit edemez.
- **Ayarlar → Ağ ve WebView** bölümündeki HTTP proxy, WebView filtreleri ve açılır pencere engelleme varsayılan olarak kapalıdır. Genel proxy yalnız ortak OkHttp istemcisini kullanan kaynaklara uygulanır. Proxy sunucusuna güvenmeniz gerekir. Kimlik doğrulama ve ayrı WebView proxy desteği yoktur. Filtre listelerini kendiniz seçip indirin. On bir listeden basit alan adı engelleri, üçüncü taraf kuralları ve alan adı istisnaları okunur. Karmaşık Adblock söz dizimi, CSS ve betikler desteklenmez. Bazı kurallar sitenin çalışmasını etkileyebilir.
- **Kaynak menüsü → Kaynak adresi** ile yalnızca güvendiğiniz yeni HTTPS alan adını girin. Bu değişiklik önceki alan adını kullanan GET ve HEAD isteklerinin sunucusunu değiştirir. Eski kimlik doğrulama başlıkları ve çerezler aktarılmaz. URL’deki veriler yeni sunucuya gider. Özel istemciler, farklı alan adları, POST istekleri, oturum açma ve değişmiş site yapısı için eklentinin güncellenmesi gerekebilir.
- PaddleOCR 3.x, kullanıcının seçtiği HTTPS sunucusunun temel OCR servisine bağlanabilir. Bu seçenek açıkken sayfa ve birleşim şeridi görselleri sunucuya gönderilir. **Ayarlar** ekranına tam servis adresini (genellikle `/ocr` ile biter) ve gerekiyorsa erişim anahtarını girin. Sunucu seçeneği varsayılan olarak kapalıdır. Yerel PaddleOCR ile aynı anda kullanılamaz.
- Dış çeviri servisleri modeli ve anahtarı oturumda tutulur. DeepL için model alanına `free` veya `pro` yazın. Diğerlerinde hesabınıza açık bir model tanımlayıcısı kullanın. Sağlayıcılar model adlarını, ödeme koşullarını veya erişim durumunu değiştirebilir. Kare bu servislerin kullanım ücretlerini karşılamaz.

## Klasörlerim

1. Ana sayfadan veya **Daha çok → Klasörlerim** yolundan **+** düğmesine dokunun. Android seçicisinde istediğiniz klasörü açıp **Bu klasörü kullan** ile izin verin. Aynı adımları tekrarlayarak farklı klasörler ekleyebilirsiniz.
2. Klasörlerim yalnızca seçtiğiniz konuma kalıcı okuma izni ister. Android bazı sistem klasörlerinin seçilmesini engeller. Dosyalar yerinde kalır. Klasör bağlantısını kaldırmak için kayda uzun basın.
3. Alt klasörleri gezebilir, listede ada göre arayabilir, bir görselden başlayabilir veya üstteki düğmeyle devam edebilirsiniz. Filtre yalnızca dosya listesini etkiler. Okuyucu aynı klasördeki bütün görselleri dosya adlarına göre doğal sırada açar. Örneğin 2.jpg, 10.jpg dosyasından önce gelir. 2500 görseli aşan klasörler 2500 sayfalık gruplar halinde açılır.
4. Bir PDF, CBZ veya ZIP seçtiğinizde kendi okuyucu oturumu açılır. Klasörlerin görselleri için son okunan dosyanın kimliği cihazda tutulur. Dosya taşınırsa veya erişim kaldırılırsa tekrar seçmek gerekebilir. Klasör izinleri başka bir telefona yedekle aktarılamaz.

## Kitaplık ve kaynaklar

- **Göz at** üzerinden bir kaynağı seçin. Popüler, yeni, arama ve filtre sonuçları kapaklı bir ızgarada gösterilir. Aşağı kaydırdığınızda sıradaki sonuçlar yüklenir. Sağ üstteki menü WebView, kullanıcı aracısı, DNS ve desteklenen eklenti ayarlarını açar.
- Serinin kapağına dokununca kaynakta bulunan açıklama, türler, yazar, çizer, yayın durumu, puan ve bölümler gösterilir. **Kitaplığa ekle** seriyi cihazda saklar. Bölüm satırına uzun basarak okundu bilgisini değiştirebilirsiniz. İndirme simgesi orijinal bölümü CBZ olarak kaydeder.
- **Kitaplık** iki sütunla açılır. Tek seri de aynı genişliği kullanır. Izgara düğmesiyle üç sütuna geçilebilir. Kaynak ve kitaplık görünümlerinin sütun tercihleri ayrıdır. Rozetler son güncellemedeki okunmamış bölüm sayısını gösterir. Bölümler seri açıldığında veya yenile düğmesiyle güncellenir.
- **Başla** ilk okunabilir bölümden başlatır. **Devam et** en son açılan sayfayı, **Sıradaki bölüm** okunmamış sonraki bölümü açar. Son sayfa yüklendiğinde bölüm okundu olarak işaretlenir. **Geçmiş** kitaplığa eklemeden açtığınız serileri de içerir. Kartlara uzun basarak ayrıntıları açabilir veya kaydı kaldırabilirsiniz. Kitaplıktan çıkarma geçmişi silmez. Geçmişten kaldırma eski bölüm konumlarını silmez.
- Ağdan okumak için ilgili eklenti kurulu olmalıdır. Kitaplığa eklemek bölümü otomatik indirmez. Kapak önbelleği Android tarafından temizlenebilir. Kitaplık ve geçmiş cihazda saklanır. Bulut eşitlemesi yoktur. Yerel PDF ve CBZ dosyaları için önceki sayfa kaydı ayrı çalışır.

## Güncellemeler ve çevrimdışı okuma

- **Güncellemeler** ekranında takvimden gün seçebilir, okunmamış bölümleri süzebilir ve yenile düğmesiyle kitaplıktaki kaynakları sırayla kontrol edebilirsiniz. Tarih kaynağın yayın tarihidir. Yayın tarihi verilmediğinde ilk kaydedildiği tarih gösterilir. Bölüm satırına dokunmak bölümü, kapağa dokunmak seriyi açar.
- **Daha çok → Ayarlar → Kitaplık** altında zamanlanmış kontrolü açabilirsiniz. Otomatik kontrol ve otomatik indirme varsayılan olarak kapalıdır. Android güç ve ağ koşulları nedeniyle işlemleri erteleyebilir. Otomatik indirme açıldığında kitaplık kontrolünde, ilk kayıttan sonra bulunan yeni bölümlerden seri başına en fazla beşi sıraya alınır.
- Bölümün yanındaki indir simgesi CBZ dosyasını sıraya ekler. Simgeye uzun basarsanız kayıt konumunu bir defalığına seçebilirsiniz. **Daha çok → İndirme kuyruğu** ilerlemeyi gösterir. Satıra dokunarak iptal edebilir, yeniden deneyebilir veya inmiş dosyayı açabilirsiniz. Android uygulamayı sonlandırırsa yarım kalan indirmeler yeniden deneme gerektirir. Uzun bölümlerde uygulamayı açık tutun.
- **Yalnızca indirilenler** kitaplık ve geçmişte yerel bölümü olmayan serileri gizler. Bu bir ağ engeli değildir. **Gizli mod** okuma konumu ve geçmiş yazımını durdurur. İndirmeler ve web oturumları ayrıca yönetilir.
- **Kategoriler** ekranında kategori oluşturup serileri işaretleyin. Kitaplıkta bir kapağa uzun basarak da kategori seçebilirsiniz. **İstatistikler** ekranı kayıtlı verilerden hesaplanır.

## Bildirimler

**Daha çok → Ayarlar → Bildirimler** ekranında yeni bölüm ve eklenti güncellemesi bildirimlerini ayrı ayrı açabilirsiniz. İkisi de başlangıçta kapalıdır. Android 13 ve üzerinde ilk açışta bildirim izni gerekir. Sistem ayarlarında kanalları ayrı ayrı sessize alabilirsiniz.

**Kitaplık kontrolü** için 6 saat, 12 saat, günlük, 3 günlük veya haftalık aralık seçin. Kitaplık ayarlarındaki zamanlamayla aynıdır. Android bağlantı ve pil durumuna göre kontrolü geciktirebilir. Kapalı bırakırsanız **Güncellemeler** ekranındaki yenileme düğmesiyle kontrol edebilirsiniz.

- İlk bölüm listesi karşılaştırma için saklanır. Sonraki kitaplık kontrollerinde bulunan yeni, okunmamış ve kilitsiz bölümler seri başına bir bildirimde toplanır. Önbellekte varsa kapak eklenir. Gizli modda yeni bölüm bildirimi oluşturulmaz.
- **Okundu olarak işaretle** bildirimdeki bölümleri işaretler. **Bölümleri gör** seriyi açar. **İndir** listedeki bölümleri indirme kuyruğuna ekler. Bildirim eylemlerinin görünmesi için cihazınıza göre bildirimi genişletmeniz gerekebilir.
- Eklenti bildirimi açıksa kontrol sırasında yalnızca eklediğiniz depolar ve kurulu eklentilerin sürüm kodları kullanılır. Aynı sürüm için bildirim tekrar gönderilmez. Bildirime dokunarak veya **Göz at → Eklenti güncellemeleri** yoluyla güncellemeleri kontrol edebilirsiniz. Kurulum için eklentiyi seçmeniz ve onaylamanız gerekir.

## Yedekleme

**Daha çok → Veri ve depolama** üzerinden yeni CBZ indirmeleri ve otomatik yedekler için bir klasör seçebilirsiniz. Önceki dosyalar otomatik taşınmaz. Uygulamanın özel klasöründeki dosyalar uygulamayı kaldırınca silinir.

Kare JSON yedeği, kitaplığı, okuma geçmişini, sayfa konumlarını, okundu işaretlerini ve kategorileri saklar. Site çerezleri, API anahtarları, eklenti APK’ları, indirilen bölüm dosyaları ve kapaklar dahil değildir. Yedekler şifrelenmez. Dosya adları, seri bağlantıları ve okuma bilgileri hassas olabilir. Yalnızca güvenilir yedekleri açın. Geri yükleme mevcut kayıtlarla birleştirir. Kaynak eklentilerini ayrıca kurmanız gerekir. Eklenti sayfalarını güncellemek için kitaplığı yenileyin. Zamanlanmış yedekleme varsayılan olarak kapalıdır. Her çalıştırma yeni bir dosya oluşturur.

## Okuma

- **Dosya aç** üzerinden PDF, CBZ/ZIP veya birden çok görsel seçin. Arşivler doğal dosya adına göre sıralanır. Şifreli belgeler desteklenmez. Büyük sayfalar bellek için küçültülür.
- Sayfanın ortasına dokunarak araçları açıp kapatın. İlk açılışta araçlar birkaç saniye sonra gizlenir. Çift dokunma ve iki parmakla yakınlaştırma desteklenir.
- Sol alttaki okuma simgesinden sağdan sola, soldan sağa, dikey sayfalı, Webtoon veya aralıklı dikey modunu seçin. Webtoon boşluksuz kaydırır. Sayfa konumu bölüme, okuma modu seriye göre kaydedilir. **Okuyucu ayarları → Varsayılan okuma modu** üzerinden yeni serilerin yönünü seçebilirsiniz. Seriye özel seçimi kaldırmak için **Okuma modu → Varsayılan** seçin. Webtoon veya aralıklı dikey modunda sonuna ulaştıktan sonra yukarı doğru bir kez daha çekin. Bölüm başında ters yönde çekerek önceki bölüme geçebilirsiniz. İndirme kuyruğundan okurken geçiş için kayıtlı bölüm sırasının ve ilgili indirmenin bulunması gerekir. Kenar kırpma yalnızca görüntüyü etkiler.
- **Okuyucu ayarları → Otomatik çeviri** görünen sayfaları sırayla işler. İlk kurulumda kapalıdır. ML Kit seçimi sonraki açılışlarda hatırlanır. Harici servisler için oturumda ayrıca onay istenir. Kapatınca yeni çeviriler durur. Sağlayıcıya daha önce gönderilen istekler ücret doğurabilir.
- **Çevir** geçerli sayfayı işler. **Aslı / Seçili dil** iki görünüm arasında geçiş yapar. **Kaydet** özgün görüntüyü veya çevirisi piksellere işlenmiş sayfayı seçilen biçimde yeniden kodlar. Orijinal korunur. Çeviri ve düzenlemeler okuyucudan çıkınca silinir. Android 9 ve üstünde varsayılan kayıpsız WebP, Android 8'de sıkıştırılmış WebP'dir. PNG, JPEG, JPEG XL ve AVIF de seçilebilir. Kayıt için önce geçici görselin boyutları doğrulanır. Android dosya seçicisinden dönüldüğünde hedefe yazılan veri tekrar okunur ve geçici dosyayla karşılaştırılır. Sağlayıcı tekrar okumaya izin vermiyorsa başka bir klasör seçin.
- **Balon düzenleme** varsayılan olarak kapalıdır. Ana ayarlardan veya okuyucu ayarlarından açıldığında balona uzun basarak metni, yazı tipini ve boyutu değiştirebilirsiniz. Üç nokta menüsünden **Alan seç** ile elle bölge çizebilirsiniz.

## Metin tanıma ve çeviri

Koyu alanlarda açık renkli metni okuyabilmek için gerektiğinde görüntünün renkleri ters çevrilmiş kopyası da taranır. Kopya yalnızca tanıma için kullanılır. Balon dışında kalan yatay satırlar yakınlık ve kontrasta göre birleştirilir. Bağlantılı balonlarda bağımsız yazı kümeleri için ek tarama yapılabilir. Bu işlemler otomatik ve elle çeviride aynıdır. Dokulu zeminler, çizimle iç içe harfler ve düşük kontrast eksik okumaya veya temizleme izlerine neden olabilir.

**Son Tren** çevrimdışı bir dizgi örneğidir. Türkçe seçildiğinde örnek çeviri hazır gelir. Diğer dillerde sayfayı çevirmek için İngilizce kaynak dilini seçin. Gerçek okuma testi için bir belge veya bölüm açın.

**Ayarlar** ekranında kaynak dili seçin. Standart metin tanıma Google Play Hizmetleri üzerinden ML Kit kullanır. Tesseract paketinde ayrıca **Metin tanıma → Tesseract · İngilizce** veya **Birlikte · ML Kit + Tesseract** seçilebilir. Birlikte seçeneği İngilizce sayfalarda iki motoru eşzamanlı çalıştırır. Konumu çakışan okumalar arasında metin uzunluğu, tanıma güveni ve bozuk karakterler dikkate alınır. Çakışmayan satırlar korunur. Tek motor hata verirse diğerinin sonucu kullanılır. Aynı balon çeviri motoruna bir kez iletilir. Bu işlem daha fazla bellek ve pil kullanabilir. Tesseract paketi İngilizce modelini içerir ve yazıyı cihazda okur. Diğer diller ML Kit ile okunur. İlk taramada eksik görünen bazı balonların içindeki yazı büyütülerek tekrar okunur. Güvensiz bölgeler çevrilmeden kalabilir. Karmaşık çizimler, balon dışı yazılar, efektler ve sıra dışı fontlar hata kaynağıdır.

Varsayılan çeviri motoru iki pakette de ücretsiz Google ML Kit'tir. İlk kullanımda gerekli modellerin indirilmesi için internet gerekir. OpenAI, Gemini, DeepSeek, Grok, Claude, OpenRouter, NVIDIA ve DeepL seçenekleri tanınan metni ilgili sağlayıcının HTTPS API'sine gönderir. Model seçimi ve API anahtarı oturumla sınırlıdır. Yalnızca kullanma izniniz olan içerikleri işleyin.

## Kaynaklar

Kare eklenti APK’larını kendi özel dizininde saklar. Android’in oluşturduğu `oat` dizini ve APK olmayan dosyalar kurulu listesine alınmaz. Kurulu satırlarında ad ve simge APK kaynaklarından yüklenir. Depo listesinde kurulu olmayan eklentilerin simgeleri deponun bildirdiği HTTPS adreslerinden alınır. Bu istekler kaynak çerezlerini ve kullanıcı bilgilerini paylaşmaz.

Kare’nin ağ istemcisi Mihon’un `UncaughtExceptionInterceptor`, `UserAgentInterceptor` ve `CloudflareInterceptor` sırasını izler. Site doğrulama istediğinde kullanıcı WebView üzerinden işlemi tamamlar. Üçüncü taraf eklentilerin kendi istemcilerine ekledikleri Brotli ve Zstandard için çalışma zamanı bağımlılıkları bulunur.

1. **Kaynaklar → Depo ekle** ile güvendiğiniz bir yayıncının HTTPS depo adresini girin. Eski `index.min.json`, `repo.json` ve yeni Mihon indeksleri desteklenir. Hazır depo yoktur.
2. Listeyi ve yayıncı parmak izini kontrol edin. Depoyu ekledikten sonra ada veya kaynak adına göre arayın, dil filtresi kullanın ve istediğiniz eklentiye dokunun. Yalnızca seçilen APK indirilir. İmzayı bağımsız olarak doğruladıktan sonra onaylayın. Ayrı bir APK dosyası da seçilebilir.
3. Depoyu tekrar açarak güncellemeleri görün. Depoyu kaldırmak kurulu eklentileri silmez. Yeni sürüm için aynı paket ve imza gerekir. Eklentiler Kare'nin özel alanında saklanır ve Kare'nin yetkileriyle çalışır. Güvenilmeyen eklentiler dosyalarınıza ve açık API anahtarlarına erişebilir.
4. Kurulu kaynağı açıp popüler serilere bakın veya arama yapın. Destekleyen kaynaklarda son güncellemeler, eklentinin arama filtreleri ve desteklenen HTTPS bağlantısını açma seçenekleri bulunur. Bölümü açabilir veya yanındaki indirme simgesiyle orijinal sayfaları CBZ olarak kaydedebilirsiniz. Dosya aç üzerinden çevrimdışı okuyabilirsiniz. İndirme sırasında ekranı açık tutun. Bölüm boyutu sınırı 510 MiB, tek görsel sınırı 32 MiB'dir.
5. Kullanıcı aracısı alanını boş bırakarak cihaz varsayılanına dönün. Aynı ekranda eklentilerin DNS sağlayıcısını ve eklentilere bildirilen içerik sınırını seçebilirsiniz. Bu sınırı uygulamak eklentiye bağlıdır. HTTPS üzerinden DNS açıldığında sağlayıcı, eklentilerin sorguladığı alan adlarını görür. Gerektiğinde kaynağı WebView'da açıp site doğrulamasını kendiniz tamamlayın. WebView ve kaynak istemcisi çerezleri paylaşır. Yapılandırılabilen eklentiler için ayarlar ekranı bulunur.

Kare, Mihon’un kaynak arayüzlerini, eklenti sınıf yükleyicisini ve ağ yardımcılarını kullanır. Source ve SourceFactory desteklenir. Eklenti yöneticisi, kullanıcı ayarları ve WebView ile doğrulama akışı Kare’ye özgüdür. Site doğrulaması gerektiğinde WebView’ı açın ve işlem bitince Tamam’a dokunun. Bir sınıfın APK’da bulunması, o sınıfı kullanan her eklentinin bütün işlemlerinin çalıştığını göstermez.

## Mihon ile karşılaştırma

Referans alınan Mihon sürümü `f0c8ccac1594433af68add8fd8ee0d02d2b1291e`. `source-api` dizinindeki 19 Kotlin dosyası projede bulunur. Compose kullanmayan Kare’de FilterList üzerindeki `@Stable` işareti çıkarıldı.

| Bileşen | Kare’deki karşılığı |
|---|---|
| Eklenti hizmetleri | Injekt üzerinden Application, Context, NetworkHelper, JavaScriptEngine, Json, ProtoBuf ve XML |
| Ağ | OkHttp 5.5.1, Brotli, Zstandard, 12 isteğe bağlı DNS sağlayıcısı, çerezler, hız sınırları |
| Ayrıştırma | Jsoup 1.24.1, kotlinx.serialization 1.13.0, xmlutil 1.0.2 |
| Kaynak kodunu çalıştırma | QuickJS 547f5b1597, RxJava 1.3.8, coroutines 1.11.0, Injekt 1.16.1 |
| Görüntüler | Android görsel okuyucusu ve imagedecoder 19 |

WebView doğrulaması kullanıcının açtığı görünür pencerede yapılır. Eklentiler uygulama içinde saklanır. Kare, telefonda başka bir uygulamanın kurduğu eklentileri kendiliğinden içe aktarmaz.

