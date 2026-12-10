#include <iostream>
using namespace std;

int main() {
    long double a, b, c;
    cin >> a >> b >> c;

    // 先判断能否构成三角形，再判断类型。
    if (a <= 0 || b <= 0 || c <= 0 ||
        a + b <= c || a + c <= b || b + c <= a) {
        cout << "no";
    } else if (a == b && b == c) {
        cout << "db";
    } else if (a == b || a == c || b == c) {
        cout << "dy";
    } else {
        cout << "yb";
    }
    cout << '\n';
    return 0;
}
