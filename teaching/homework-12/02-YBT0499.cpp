#include <iostream>
using namespace std;

int main() {
    long long n;
    cin >> n;

    // 除以 2 的余数为 0，就是偶数。
    if (n % 2 == 0) {
        cout << "Yes";
    } else {
        cout << "No";
    }
    cout << '\n';
    return 0;
}
