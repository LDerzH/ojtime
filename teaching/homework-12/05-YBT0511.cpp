#include <iostream>
using namespace std;

int main() {
    int n;
    cin >> n;

    // “同时”表示两个条件都成立，用 && 连接。
    if (n % 3 == 0 && n % 5 == 0) {
        cout << "YES";
    } else {
        cout << "NO";
    }
    cout << '\n';
    return 0;
}
