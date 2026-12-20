// Package wa يغلّف مكتبة whatsmeow ليستعملها تطبيق أندرويد عبر gomobile.
package wa

import (
	"context"
	"fmt"
	"strings"
	"sync"
	"time"

	_ "github.com/mattn/go-sqlite3"
	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/proto/waE2E"
	"go.mau.fi/whatsmeow/store/sqlstore"
	"go.mau.fi/whatsmeow/types"
	"go.mau.fi/whatsmeow/types/events"
	waLog "go.mau.fi/whatsmeow/util/log"
	"google.golang.org/protobuf/proto"
)

// Listener يستقبل أحداث الاتصال في التطبيق.
type Listener interface {
	OnQR(code string)
	OnState(state string) // connected | disconnected | loggedout | paired
}

var (
	mu   sync.Mutex
	cli  *whatsmeow.Client
	lis  Listener
	qrOn bool
)

// fwd يمرّر التحذيرات والأخطاء إلى التطبيق لتظهر سبب فشل الربط.
type fwd struct{}

func (fwd) Warnf(m string, a ...interface{})  { emit("log:" + fmt.Sprintf(m, a...)) }
func (fwd) Errorf(m string, a ...interface{}) { emit("log:" + fmt.Sprintf(m, a...)) }
func (fwd) Infof(m string, a ...interface{})  {}
func (fwd) Debugf(m string, a ...interface{}) {}
func (f fwd) Sub(string) waLog.Logger         { return f }

func emit(s string) {
	if lis != nil {
		lis.OnState(s)
	}
}

// Init يفتح قاعدة الجلسة (ملف على الجهاز) ويجهّز العميل.
func Init(dbPath string, l Listener) error {
	mu.Lock()
	defer mu.Unlock()
	lis = l
	if cli != nil {
		return nil
	}
	ctx := context.Background()
	container, err := sqlstore.New(ctx, "sqlite3", "file:"+dbPath+"?_foreign_keys=on", waLog.Noop)
	if err != nil {
		return err
	}
	dev, err := container.GetFirstDevice(ctx)
	if err != nil {
		return err
	}
	c := whatsmeow.NewClient(dev, fwd{})
	c.EnableAutoReconnect = true
	c.AddEventHandler(func(evt interface{}) {
		switch evt.(type) {
		case *events.Connected:
			emit("connected")
		case *events.Disconnected:
			emit("disconnected")
		case *events.LoggedOut:
			emit("loggedout")
		case *events.PairSuccess:
			emit("paired")
		}
	})
	cli = c
	return nil
}

// IsLinked: هل الجهاز مربوط بحساب واتساب؟
func IsLinked() bool {
	mu.Lock()
	defer mu.Unlock()
	return cli != nil && cli.Store != nil && cli.Store.ID != nil
}

func IsConnected() bool {
	mu.Lock()
	defer mu.Unlock()
	return cli != nil && cli.IsConnected()
}

// Connect: إن كان مربوطاً يتصل، وإلا يبدأ بث رموز QR إلى Listener.
func Connect() error {
	mu.Lock()
	c := cli
	mu.Unlock()
	if c == nil {
		return fmt.Errorf("not initialised")
	}
	if c.Store.ID == nil {
		qr, err := c.GetQRChannel(context.Background())
		if err != nil {
			return err
		}
		if err := c.Connect(); err != nil {
			return err
		}
		go func() {
			for item := range qr {
				if item.Event == "code" && lis != nil {
					lis.OnQR(item.Code)
				}
			}
		}()
		return nil
	}
	if c.IsConnected() {
		return nil
	}
	return c.Connect()
}

// ConnectForPair: اتصال بدون قناة QR، مخصص للربط برمز الهاتف.
func ConnectForPair() error {
	mu.Lock()
	c := cli
	mu.Unlock()
	if c == nil {
		return fmt.Errorf("not initialised")
	}
	if c.Store.ID != nil {
		return fmt.Errorf("already linked")
	}
	if c.IsConnected() {
		c.Disconnect()
		time.Sleep(500 * time.Millisecond)
	}
	if err := c.Connect(); err != nil {
		return err
	}
	time.Sleep(2 * time.Second)
	return nil
}

// PairPhone: الربط برمز من 8 خانات بدل مسح QR. يُستدعى بعد Connect() لجهاز غير مربوط.
func PairPhone(phone string) (string, error) {
	mu.Lock()
	c := cli
	mu.Unlock()
	if c == nil {
		return "", fmt.Errorf("not initialised")
	}
	if !c.IsConnected() {
		if err := c.Connect(); err != nil {
			return "", err
		}
		time.Sleep(2 * time.Second)
	}
	return c.PairPhone(context.Background(), digits(phone), true, whatsmeow.PairClientChrome, "Chrome (Android)")
}

func digits(s string) string {
	var b strings.Builder
	for _, r := range s {
		if r >= '0' && r <= '9' {
			b.WriteRune(r)
		}
	}
	return b.String()
}

// Send يرسل رسالة نصية إلى رقم بالصيغة الدولية (أرقام فقط).
func Send(phone, text string) error {
	mu.Lock()
	c := cli
	mu.Unlock()
	if c == nil || c.Store.ID == nil {
		return fmt.Errorf("not linked")
	}
	if !c.IsConnected() {
		if err := c.Connect(); err != nil {
			return err
		}
		time.Sleep(2 * time.Second)
	}
	jid := types.NewJID(digits(phone), types.DefaultUserServer)
	ctx, cancel := context.WithTimeout(context.Background(), 40*time.Second)
	defer cancel()
	_, err := c.SendMessage(ctx, jid, &waE2E.Message{Conversation: proto.String(text)})
	return err
}

func Disconnect() {
	mu.Lock()
	c := cli
	mu.Unlock()
	if c != nil {
		c.Disconnect()
	}
}

// Logout يفك الربط نهائياً.
func Logout() error {
	mu.Lock()
	c := cli
	mu.Unlock()
	if c == nil {
		return nil
	}
	return c.Logout(context.Background())
}
