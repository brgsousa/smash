#import <UIKit/UIKit.h>
#import "com/bruno/smash/MainActivity.h"

static ComBrunoSmashMainActivity *game;
static UIViewController *root;

void SmashMessage(NSString *message) {
    if (root.presentedViewController) return;
    UIAlertController *alert=[UIAlertController alertControllerWithTitle:@"S.M.A.S.H."
        message:message preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:@"OK" style:UIAlertActionStyleDefault handler:nil]];
    [root presentViewController:alert animated:YES completion:nil];
}

void SmashPrompt(BOOL address, BOOL first, NSString *initial) {
    if(root.presentedViewController) return;
    UIAlertController *alert=[UIAlertController alertControllerWithTitle:address?@"Entrar pelo IP":@"Seu nickname"
        message:address?@"Digite o IPv4 do anfitrião na mesma rede Wi-Fi.":@"Escolha um nome de até 14 caracteres."
        preferredStyle:UIAlertControllerStyleAlert];
    [alert addTextFieldWithConfigurationHandler:^(UITextField *field){
        field.text=initial;
        field.placeholder=address?@"192.168.1.10":@"Nickname";
        if(address) field.keyboardType=UIKeyboardTypeNumbersAndPunctuation;
    }];
    __weak UIAlertController *weakAlert=alert;
    UIAlertAction *accept=[UIAlertAction actionWithTitle:address?@"Entrar":@"Salvar"
        style:UIAlertActionStyleDefault handler:^(UIAlertAction *action){
        [game acceptWithNSString:weakAlert.textFields.firstObject.text withBoolean:address withBoolean:first];
    }];
    [alert addAction:accept];
    if(!first) [alert addAction:[UIAlertAction actionWithTitle:@"Cancelar" style:UIAlertActionStyleCancel handler:nil]];
    UITextField *field=alert.textFields.firstObject;
    void (^validate)(void)=^{
        NSString *s=[field.text stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
        accept.enabled=s.length>0 && s.length<=(address?15:14);
    };
    validate();
    [field addAction:[UIAction actionWithHandler:^(UIAction *action){ validate(); }] forControlEvents:UIControlEventEditingChanged];
    [root presentViewController:alert animated:YES completion:nil];
}

@interface Arena : UIView
@property(nonatomic,strong) NSMapTable<UITouch *,NSNumber *> *ids;
@property(nonatomic) int sequence;
@end
@implementation Arena
- (void)tick:(CADisplayLink *)link { [self setNeedsDisplay]; }
- (void)drawRect:(CGRect)rect {
    CGFloat h=self.bounds.size.height;
    if(h<1) return;
    CGContextScaleCTM(UIGraphicsGetCurrentContext(),h/720,h/720);
    [game renderWithInt:(int)(self.bounds.size.width*720/h) withInt:720];
}
- (void)send:(NSSet<UITouch *> *)touches action:(int)action {
    for(UITouch *touch in touches){
        if(action==0) [self.ids setObject:@(++_sequence) forKey:touch];
        NSNumber *finger=[self.ids objectForKey:touch];
        if(!finger) continue;
        CGPoint pt=[touch locationInView:self];
        CGFloat scale=720/self.bounds.size.height;
        [game touchWithInt:action withInt:finger.intValue withFloat:pt.x*scale withFloat:pt.y*scale];
        if(action==1 || action==3) [self.ids removeObjectForKey:touch];
    }
}
- (void)touchesBegan:(NSSet *)t withEvent:(UIEvent *)e { [self send:t action:0]; }
- (void)touchesMoved:(NSSet *)t withEvent:(UIEvent *)e { [self send:t action:2]; }
- (void)touchesEnded:(NSSet *)t withEvent:(UIEvent *)e { [self send:t action:1]; }
- (void)touchesCancelled:(NSSet *)t withEvent:(UIEvent *)e { [self send:t action:3]; }
@end

@interface AppDelegate : UIResponder <UIApplicationDelegate>
@property(nonatomic,strong) UIWindow *window;
@end
@implementation AppDelegate
- (BOOL)application:(UIApplication *)app didFinishLaunchingWithOptions:(NSDictionary *)options {
    self.window=[[UIWindow alloc] initWithFrame:UIScreen.mainScreen.bounds];
    root=[UIViewController new];
    root.view.backgroundColor=UIColor.blackColor;
    self.window.rootViewController=root;
    Arena *arena=[Arena new];
    arena.ids=[NSMapTable weakToStrongObjectsMapTable];
    arena.multipleTouchEnabled=YES;
    arena.translatesAutoresizingMaskIntoConstraints=NO;
    [root.view addSubview:arena];
    UILayoutGuide *safe=root.view.safeAreaLayoutGuide;
    [NSLayoutConstraint activateConstraints:@[
        [arena.leftAnchor constraintEqualToAnchor:safe.leftAnchor],
        [arena.rightAnchor constraintEqualToAnchor:safe.rightAnchor],
        [arena.topAnchor constraintEqualToAnchor:safe.topAnchor],
        [arena.bottomAnchor constraintEqualToAnchor:safe.bottomAnchor]]];
    game=[ComBrunoSmashMainActivity new];
    [self.window makeKeyAndVisible];
    [game launch];
    CADisplayLink *link=[CADisplayLink displayLinkWithTarget:arena selector:@selector(tick:)];
    link.preferredFramesPerSecond=60;
    [link addToRunLoop:NSRunLoop.mainRunLoop forMode:NSRunLoopCommonModes];
    app.idleTimerDisabled=YES;
    return YES;
}
- (void)applicationDidEnterBackground:(UIApplication *)app { [game pause]; }
- (void)applicationWillEnterForeground:(UIApplication *)app { [game resume]; }
@end
int main(int argc,char **argv){
    @autoreleasepool { return UIApplicationMain(argc,argv,nil,NSStringFromClass(AppDelegate.class)); }
}
