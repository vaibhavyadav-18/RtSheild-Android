"""
RtShield — TinyBERT Scam Detection Model Training Script

Trains a TinyBERT-4L model for binary scam classification.
Includes India-specific scam phrases (UPI, KYC, Aadhaar, etc.)
Exports to TFLite with INT8 quantization (target: <15MB).

Requirements:
    pip install transformers tensorflow scikit-learn pandas

Usage:
    python train_tinybert.py
"""

import os
import urllib.request
import zipfile
import pandas as pd
import numpy as np
import tensorflow as tf
from transformers import TFAutoModelForSequenceClassification, AutoTokenizer

print("=" * 60)
print("RtShield — TinyBERT Scam Model Training")
print("=" * 60)

# ═══════════════════════════════════════════════════════════
# 1. DOWNLOAD BASE DATASET
# ═══════════════════════════════════════════════════════════
print("\n--- Downloading SMS Spam Collection ---")
os.makedirs('data', exist_ok=True)
url = "https://archive.ics.uci.edu/ml/machine-learning-databases/00228/smsspamcollection.zip"
zip_path = "data/smsspamcollection.zip"
if not os.path.exists(zip_path):
    urllib.request.urlretrieve(url, zip_path)
    with zipfile.ZipFile(zip_path, 'r') as zip_ref:
        zip_ref.extractall("data/")

sms_df = pd.read_csv('data/SMSSpamCollection', sep='\t', names=['label', 'text'])
sms_df['label'] = sms_df['label'].map({'spam': 1, 'ham': 0})

# ═══════════════════════════════════════════════════════════
# 2. SYNTHETIC SCAM PHRASES (Voice Call Focused)
# ═══════════════════════════════════════════════════════════
print("--- Adding Synthetic Scam Phrases ---")

synthetic_scams = [
    # OTP / Verification
    "can you give me your otp",
    "please share your one time password",
    "verify your identity by stating the six digit code",
    "we sent a verification code to your phone what is it",
    "i need your otp to process the refund",
    "do not share this otp with anyone please read it to me",
    "please verify your account with the passcode sent to your device",
    "read me the code we just texted you",

    # Bank / Financial
    "your bank account is compromised send your zelle transfer to this safe account",
    "to stop the fraud wire the funds to our secure vault",
    "we need to reverse the zelle charge please accept the request",
    "verify your zelle payment of five hundred dollars right now",
    "your credit card has been used for a suspicious transaction",
    "we are calling from your bank verification department",

    # Tech support
    "tech support here please download anydesk so i can control your screen",
    "install teamviewer so i can fix your computer",
    "your computer has a virus please go to the command prompt",
    "microsoft support speaking your license is expired",
    "we detected suspicious activity on your ip address",
    "this is amazon you have a fraudulent charge of eight hundred dollars",

    # Government / Legal threats
    "the irs is filing a lawsuit against you pay the fine via gift cards",
    "your social security number has been compromised",
    "there is an arrest warrant in your name",
    "this is a call from the federal government",
    "do not hang up the phone or the local police will arrest you",
    "your tax return has been flagged for fraud",

    # Refund / Overpayment
    "your refund was accidentally overpaid you must send the money back",
    "we sent you double the refund please return the extra amount",

    # Gift card
    "please go to target and buy five hundred dollars in google play gift cards",
    "i need you to purchase itunes gift cards as payment",
    "read me the gift card numbers on the back",

    # ══════════════════════════════════
    # INDIA-SPECIFIC SCAMS
    # ══════════════════════════════════

    # UPI Scams
    "share your upi pin to verify the payment",
    "enter your upi id for the refund",
    "i am sending a collect request please accept it",
    "your phonepe account needs verification share your pin",
    "google pay is sending you a cashback enter your upi pin",
    "paytm refund initiated enter your upi pin to receive",
    "bhim app requires upi pin verification",

    # KYC / Aadhaar / PAN
    "your kyc is expiring please update it immediately",
    "link your aadhaar card to your bank account now or it will be blocked",
    "share your aadhaar number for verification",
    "pan card verification is required or your account will be suspended",
    "your e-kyc is incomplete your account will be frozen",
    "rbi has mandated kyc update do it now",

    # Indian Banking
    "this is sbi customer care your account has been compromised",
    "icici bank fraud department calling about unauthorized transaction",
    "hdfc bank is suspending your account due to suspicious activity",
    "rbi notification your bank account will be blocked in 24 hours",
    "your fixed deposit is maturing please share your account details",

    # Indian Tax / Government
    "income tax refund of fifty thousand rupees is pending",
    "gst registration is being cancelled take action now",
    "this is the income tax department your pan has been flagged",
    "customs has seized a parcel in your name pay the fine",
    "trai is disconnecting your mobile number",
    "your sim card will be deactivated in two hours",

    # Indian Prize / Lottery
    "congratulations you won ten lakh rupees in kaun banega crorepati",
    "you have been selected for a prize of five lakh rupees",
    "claim your reward from reliance jio lucky draw",

    # Urgency patterns
    "act immediately or your account will be permanently closed",
    "this is your last chance to respond",
    "do this right now or face legal consequences",
    "hurry before the deadline expires",
    "you must respond within the next thirty minutes"
]

# Synthetic safe phrases
synthetic_safe = [
    "can you help me with my homework",
    "please pick up some milk from the store",
    "what is the weather like today",
    "can you tell me a joke",
    "what time is my meeting tomorrow",
    "set an alarm for seven am",
    "can you give me the remote control",
    "please call mom for me",
    "how was your day at work",
    "what should we have for dinner tonight",
    "did you pick up the kids from school",
    "the grocery store closes at nine",
    "i need to renew my passport",
    "can you check if the mail arrived",
    "let me know when you reach home safely",
    "thanks for helping me out yesterday",
    "the movie starts at seven thirty",
    "happy birthday wish you all the best",
    "are you coming to the party tomorrow",
    "the doctor appointment is at three"
]

syn_scam_df = pd.DataFrame({'text': synthetic_scams, 'label': 1})
syn_safe_df = pd.DataFrame({'text': synthetic_safe, 'label': 0})
df = pd.concat([sms_df, syn_scam_df, syn_safe_df], ignore_index=True)

# Class weighting
scam_ratio = len(df[df['label'] == 0]) / len(df[df['label'] == 1])
class_weights = {0: 1.0, 1: scam_ratio * 1.5}
print(f"Dataset: {len(df)} samples (scam_weight={class_weights[1]:.2f})")

# ═══════════════════════════════════════════════════════════
# 3. TOKENIZE WITH TINYBERT TOKENIZER
# ═══════════════════════════════════════════════════════════
print("\n--- Tokenizing with TinyBERT tokenizer ---")

MODEL_NAME = "huawei-noah/TinyBERT_General_4L_312D"
MAX_LEN = 64

tokenizer = AutoTokenizer.from_pretrained(MODEL_NAME)

from sklearn.model_selection import train_test_split

texts_train, texts_val, labels_train, labels_val = train_test_split(
    df['text'].tolist(), df['label'].tolist(),
    test_size=0.2, stratify=df['label'], random_state=42
)

train_enc = tokenizer(texts_train, truncation=True, padding='max_length',
                      max_length=MAX_LEN, return_tensors='tf')
val_enc = tokenizer(texts_val, truncation=True, padding='max_length',
                    max_length=MAX_LEN, return_tensors='tf')

# Create datasets with sample weights
train_dataset = tf.data.Dataset.from_tensor_slices((dict(train_enc), labels_train))

def add_sample_weights(inputs, label):
    weight = tf.cond(
        tf.equal(label, 1),
        lambda: tf.constant(class_weights[1], dtype=tf.float32),
        lambda: tf.constant(class_weights[0], dtype=tf.float32)
    )
    return inputs, label, weight

train_dataset = train_dataset.map(add_sample_weights).shuffle(5000).batch(16)
val_dataset = tf.data.Dataset.from_tensor_slices((dict(val_enc), labels_val)).batch(32)

# ═══════════════════════════════════════════════════════════
# 4. TRAIN TINYBERT
# ═══════════════════════════════════════════════════════════
print("\n--- Training TinyBERT (4 layers, 312 hidden) ---")

model = TFAutoModelForSequenceClassification.from_pretrained(
    MODEL_NAME, num_labels=2
)

optimizer = tf.keras.optimizers.Adam(learning_rate=3e-5)
loss = tf.keras.losses.SparseCategoricalCrossentropy(from_logits=True)
model.compile(optimizer=optimizer, loss=loss, metrics=['accuracy'])

model.fit(train_dataset, epochs=4, validation_data=val_dataset)

# ═══════════════════════════════════════════════════════════
# 5. EXPORT TO TFLITE (INT8 Quantized, NO Select TF Ops)
# ═══════════════════════════════════════════════════════════
print("\n--- Converting to TFLite (INT8 quantized) ---")

class TFLiteWrapper(tf.Module):
    def __init__(self, model):
        self.model = model

    @tf.function(input_signature=[
        tf.TensorSpec(shape=[1, MAX_LEN], dtype=tf.int32, name="input_ids"),
        tf.TensorSpec(shape=[1, MAX_LEN], dtype=tf.int32, name="attention_mask")
    ])
    def serve(self, input_ids, attention_mask):
        return self.model(input_ids=input_ids, attention_mask=attention_mask).logits

wrapper = TFLiteWrapper(model)
concrete_func = wrapper.serve.get_concrete_function()

converter = tf.lite.TFLiteConverter.from_concrete_functions([concrete_func])

# INT8 quantization for maximum size reduction
converter.optimizations = [tf.lite.Optimize.DEFAULT]

# Representative dataset for full integer quantization
def representative_data_gen():
    for i in range(min(200, len(texts_train))):
        enc = tokenizer(
            texts_train[i], truncation=True, padding='max_length',
            max_length=MAX_LEN, return_tensors='np'
        )
        yield [
            enc['input_ids'].astype(np.int32),
            enc['attention_mask'].astype(np.int32)
        ]

converter.representative_dataset = representative_data_gen

# Use ONLY TFLite builtins (no Select TF Ops = smaller binary)
converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]

try:
    tflite_model = converter.convert()
except Exception as e:
    print(f"Full INT8 failed ({e}), falling back to dynamic range quantization...")
    converter2 = tf.lite.TFLiteConverter.from_concrete_functions([concrete_func])
    converter2.optimizations = [tf.lite.Optimize.DEFAULT]
    converter2.target_spec.supported_ops = [
        tf.lite.OpsSet.TFLITE_BUILTINS,
        tf.lite.OpsSet.SELECT_TF_OPS
    ]
    tflite_model = converter2.convert()

# ═══════════════════════════════════════════════════════════
# 6. SAVE
# ═══════════════════════════════════════════════════════════
output_dir = os.path.join("app", "src", "main", "assets")
os.makedirs(output_dir, exist_ok=True)

output_path = os.path.join(output_dir, "scam_model.tflite")
with open(output_path, "wb") as f:
    f.write(tflite_model)

size_mb = len(tflite_model) / (1024 * 1024)
print(f"\n{'=' * 60}")
print(f"✅ Model exported: {output_path}")
print(f"   Size: {size_mb:.1f} MB")
print(f"   Input length: {MAX_LEN} tokens")
print(f"   Architecture: TinyBERT 4L-312D")
print(f"   Quantization: INT8 (or dynamic range fallback)")
print(f"{'=' * 60}")

# Also save the tokenizer vocab for Android
vocab_path = os.path.join(output_dir, "vocab.txt")
vocab = tokenizer.get_vocab()
sorted_vocab = sorted(vocab.items(), key=lambda x: x[1])
with open(vocab_path, 'w', encoding='utf-8') as f:
    for token, _ in sorted_vocab:
        f.write(token + '\n')

print(f"✅ Vocab exported: {vocab_path} ({len(vocab)} tokens)")
